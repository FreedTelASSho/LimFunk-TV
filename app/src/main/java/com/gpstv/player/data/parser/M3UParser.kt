package com.gpstv.player.data.parser

import com.gpstv.player.data.model.Channel
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Parser #EXTM3U berbasis streaming (baris demi baris) agar hemat RAM di STB.
 * Mendukung atribut standar: tvg-id, tvg-name, tvg-logo, group-title, url-tvg, #EXTGRP,
 * serta tag header opsional #EXTVLCOPT:http-*.
 */
object M3UParser {

    data class ParseResult(
        val channels: List<Channel>,
        val epgUrl: String?,
        val hasPlaylistHeader: Boolean
    )

    private val ATTR_REGEX = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")

    fun parse(inputStream: InputStream): ParseResult {
        val channels = mutableListOf<Channel>()
        var epgUrl: String? = null
        var hasHeader = false

        var pendingName: String? = null
        var pendingId: String? = null
        var pendingLogo: String? = null
        var pendingGroup: String? = null
        var pendingUserAgent: String? = null
        var pendingReferer: String? = null
        var pendingOrigin: String? = null
        var pendingCookie: String? = null

        var isFirstLine = true

        BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { reader ->
            while (true) {
                var line = reader.readLine() ?: break
                if (isFirstLine) {
                    isFirstLine = false
                    if (line.startsWith("\uFEFF")) {
                        line = line.substring(1)
                    }
                }
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue

                when {
                    trimmed.startsWith("#EXTM3U", ignoreCase = true) -> {
                        hasHeader = true
                        val attrs = parseAttributes(trimmed)
                        epgUrl = attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: epgUrl
                    }

                    trimmed.startsWith("#EXTINF:", ignoreCase = true) -> {
                        hasHeader = true
                        val attrs = parseAttributes(trimmed)
                        val displayName = extractDisplayTitle(trimmed)
                        pendingId = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
                        pendingLogo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                        pendingGroup = attrs["group-title"]?.takeIf { it.isNotBlank() }
                        pendingName = displayName.ifBlank {
                            attrs["tvg-name"].orEmpty().trim()
                        }
                        // Reset header per entry sebelum membaca tag #EXTVLCOPT berikutnya
                        pendingUserAgent = null
                        pendingReferer = null
                        pendingOrigin = null
                        pendingCookie = null
                    }

                    trimmed.startsWith("#EXTGRP:", ignoreCase = true) -> {
                        val grp = trimmed.substringAfter(":").trim()
                        if (grp.isNotEmpty() && pendingGroup.isNullOrBlank()) {
                            pendingGroup = grp
                        }
                    }

                    trimmed.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = trimmed.substringAfter(":").trim()
                        when {
                            opt.startsWith("http-user-agent=", ignoreCase = true) ->
                                pendingUserAgent = opt.substringAfter("=").trim().ifEmpty { null }
                            opt.startsWith("http-referrer=", ignoreCase = true) ->
                                pendingReferer = opt.substringAfter("=").trim().ifEmpty { null }
                            opt.startsWith("http-referer=", ignoreCase = true) ->
                                pendingReferer = opt.substringAfter("=").trim().ifEmpty { null }
                            opt.startsWith("http-origin=", ignoreCase = true) ->
                                pendingOrigin = opt.substringAfter("=").trim().ifEmpty { null }
                            opt.startsWith("http-cookie=", ignoreCase = true) ->
                                pendingCookie = opt.substringAfter("=").trim().ifEmpty { null }
                        }
                    }

                    trimmed.startsWith("#") -> {
                        // Abaikan tag/komentar lain yang belum digunakan pada versi basic
                    }

                    isSupportedStreamUrl(trimmed) -> {
                        val number = channels.size + 1
                        val name = pendingName?.takeIf { it.isNotBlank() } ?: "Saluran $number"
                        val group = pendingGroup?.takeIf { it.isNotBlank() } ?: DEFAULT_GROUP
                        val id = pendingId?.takeIf { it.isNotBlank() }
                            ?: shortHash("$name|$trimmed")

                        channels.add(
                            Channel(
                                id = id,
                                number = number,
                                name = name,
                                group = group,
                                logoUrl = pendingLogo,
                                streamUrl = trimmed,
                                userAgent = pendingUserAgent,
                                referer = pendingReferer,
                                origin = pendingOrigin,
                                cookie = pendingCookie
                            )
                        )

                        pendingName = null
                        pendingId = null
                        pendingLogo = null
                        pendingGroup = null
                        pendingUserAgent = null
                        pendingReferer = null
                        pendingOrigin = null
                        pendingCookie = null
                    }
                }
            }
        }

        return ParseResult(
            channels = channels,
            epgUrl = epgUrl,
            hasPlaylistHeader = hasHeader
        )
    }

    private fun parseAttributes(line: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        ATTR_REGEX.findAll(line).forEach { match ->
            result[match.groupValues[1].lowercase()] = match.groupValues[2].trim()
        }
        return result
    }

    private fun extractDisplayTitle(extInfLine: String): String {
        var inQuotes = false
        var lastCommaIndex = -1
        for (i in extInfLine.indices) {
            val c = extInfLine[i]
            if (c == '"') {
                inQuotes = !inQuotes
            } else if (c == ',' && !inQuotes) {
                lastCommaIndex = i
            }
        }
        return if (lastCommaIndex >= 0 && lastCommaIndex + 1 < extInfLine.length) {
            extInfLine.substring(lastCommaIndex + 1).trim()
        } else {
            ""
        }
    }

    private fun isSupportedStreamUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("rtsp://") ||
            lower.startsWith("rtmp://")
    }

    private fun shortHash(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(StandardCharsets.UTF_8))
        return buildString(12) {
            for (i in 0 until 6) {
                append("%02x".format(bytes[i]))
            }
        }
    }

    const val DEFAULT_GROUP = "Umum"
}
