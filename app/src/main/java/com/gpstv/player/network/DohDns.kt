package com.gpstv.player.network

import android.util.Log
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolver DNS-over-HTTPS (DoH) ringan menggunakan Cloudflare & Google DNS.
 * Jika DoH gagal atau perangkat offline, otomatis fallback ke DNS sistem.
 */
class DohDns : Dns {

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(Dns.SYSTEM)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    private val dohEndpoints = listOf(
        "https://cloudflare-dns.com/dns-query?name=%s&type=A",
        "https://dns.google/resolve?name=%s&type=A"
    )

    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim().lowercase()
        if (cleanHost.isEmpty()) throw UnknownHostException("Empty hostname")

        // Hindari rekursi pada host DoH sendiri atau alamat IP langsung
        if (isIpLiteral(cleanHost) || cleanHost == "localhost" || isDohHost(cleanHost)) {
            return Dns.SYSTEM.lookup(hostname)
        }

        val now = System.currentTimeMillis()
        cache[cleanHost]?.let { entry ->
            if (entry.expiresAtMs > now && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        // Coba DNS sistem dahulu agar cepat; jika gagal, coba DoH.
        val systemError = try {
            val sysResult = Dns.SYSTEM.lookup(hostname)
            if (sysResult.isNotEmpty()) {
                cache[cleanHost] = CacheEntry(sysResult, now + SYSTEM_CACHE_TTL_MS)
                return sysResult
            }
            null
        } catch (e: Exception) {
            e
        }

        val dohResult = resolveViaDoh(cleanHost)
        if (dohResult.isNotEmpty()) {
            cache[cleanHost] = CacheEntry(dohResult, now + DOH_CACHE_TTL_MS)
            return dohResult
        }

        throw UnknownHostException("Gagal resolve host: $hostname").apply {
            if (systemError != null) initCause(systemError)
        }
    }

    private fun resolveViaDoh(hostname: String): List<InetAddress> {
        val encoded = URLEncoder.encode(hostname, "UTF-8")
        for (template in dohEndpoints) {
            val url = template.format(encoded)
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .build()
            try {
                bootstrapClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) return@use
                    val json = JSONObject(body)
                    if (json.optInt("Status", -1) != 0) return@use
                    val answers = json.optJSONArray("Answer") ?: return@use
                    val ips = mutableListOf<InetAddress>()
                    for (i in 0 until answers.length()) {
                        val item = answers.optJSONObject(i) ?: continue
                        if (item.optInt("type") == 1) { // Record A (IPv4)
                            val ip = item.optString("data").trim()
                            if (ip.isNotEmpty() && IPV4_REGEX.matches(ip)) {
                                ips.add(InetAddress.getByName(ip))
                            }
                        }
                    }
                    if (ips.isNotEmpty()) return ips
                }
            } catch (e: Exception) {
                Log.w(TAG, "DoH lookup gagal untuk $hostname via $url: ${e.message}")
            }
        }
        return emptyList()
    }

    private fun isDohHost(host: String): Boolean {
        return host == "cloudflare-dns.com" || host == "dns.google"
    }

    private fun isIpLiteral(host: String): Boolean {
        return IPV4_REGEX.matches(host) || host.contains(':')
    }

    companion object {
        private const val TAG = "LimFunkTvDoH"
        private const val SYSTEM_CACHE_TTL_MS = 2 * 60 * 1000L
        private const val DOH_CACHE_TTL_MS = 5 * 60 * 1000L
        private val IPV4_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    }
}
