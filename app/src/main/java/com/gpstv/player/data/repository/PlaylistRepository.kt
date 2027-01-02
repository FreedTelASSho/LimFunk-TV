package com.gpstv.player.data.repository

import android.content.Context
import com.gpstv.player.BuildConfig
import com.gpstv.player.data.model.Category
import com.gpstv.player.data.model.Channel
import com.gpstv.player.data.parser.M3UParser
import com.gpstv.player.network.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class PlaylistRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheFile = File(appContext.cacheDir, CACHE_FILE_NAME)
    private val cacheTempFile = File(appContext.cacheDir, "$CACHE_FILE_NAME.tmp")

    sealed class LoadResult {
        data class Success(
            val channels: List<Channel>,
            val fromCache: Boolean,
            val notice: String? = null
        ) : LoadResult()

        data class Error(
            val message: String,
            val httpCode: Int? = null
        ) : LoadResult()
    }

    suspend fun loadChannels(forceRefresh: Boolean = false): LoadResult =
        withContext(Dispatchers.IO) {
            val playlistUrl = BuildConfig.STATIC_PLAYLIST_URL.trim()

            // Jika URL jarak jauh belum diisi, gunakan playlist FTA bawaan (assets/playlist_fta.m3u).
            if (playlistUrl.isEmpty()) {
                val bundled = readBundledChannels()
                return@withContext if (bundled.isNotEmpty()) {
                    LoadResult.Success(channels = bundled, fromCache = true)
                } else {
                    LoadResult.Error(message = "Playlist bawaan kosong atau tidak ditemukan.")
                }
            }

            // Jika tidak dipaksa refresh dan cache masih segar, gunakan cache lokal terlebih dahulu.
            if (!forceRefresh && isCacheFresh()) {
                val cached = readCachedChannels()
                if (cached.isNotEmpty()) {
                    return@withContext LoadResult.Success(channels = cached, fromCache = true)
                }
            }

            // Unduh playlist dari URL statis menggunakan OkHttp standar (followRedirects + gzip + DoH).
            val request = Request.Builder()
                .url(playlistUrl)
                .get()
                .build()

            try {
                HttpClientProvider.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val code = response.code
                        val fallback = readCachedChannels()
                        val msg = buildHttpErrorMessage(code)
                        return@withContext if (fallback.isNotEmpty()) {
                            LoadResult.Success(
                                channels = fallback,
                                fromCache = true,
                                notice = "$msg — menampilkan cache lokal."
                            )
                        } else {
                            LoadResult.Error(message = msg, httpCode = code)
                        }
                    }

                    val body = response.body
                        ?: return@withContext fallbackOrError("Respons server kosong.")

                    // Tulis ke file sementara secara atomik agar tahan mati lampu di STB.
                    body.byteStream().use { input ->
                        FileOutputStream(cacheTempFile).use { output ->
                            input.copyTo(output)
                        }
                    }

                    val parsed = FileInputStream(cacheTempFile).use { M3UParser.parse(it) }
                    if (parsed.channels.isEmpty()) {
                        cacheTempFile.delete()
                        val reason = if (!parsed.hasPlaylistHeader) {
                            "Respons server bukan format playlist #EXTM3U (mungkin halaman HTML atau dibatasi server)."
                        } else {
                            "Playlist berhasil dibuka tetapi tidak ada saluran yang tersedia."
                        }
                        return@withContext fallbackOrError(reason)
                    }

                    if (cacheFile.exists()) cacheFile.delete()
                    cacheTempFile.renameTo(cacheFile)
                    prefs.edit().putLong(KEY_CACHE_SAVED_MS, System.currentTimeMillis()).apply()

                    LoadResult.Success(channels = parsed.channels, fromCache = false)
                }
            } catch (e: Exception) {
                cacheTempFile.delete()
                val errMsg = "Gagal terhubung ke server playlist: ${e.message ?: "kesalahan jaringan"}"
                return@withContext fallbackOrError(errMsg)
            }
        }

    fun buildCategories(channels: List<Channel>): List<Category> {
        val grouped = channels.groupBy { it.group }
        val result = mutableListOf(
            Category(
                id = Category.ID_ALL,
                title = "SEMUA",
                count = channels.size
            )
        )
        grouped.keys.sortedBy { it.lowercase() }.forEach { groupName ->
            result.add(
                Category(
                    id = groupName,
                    title = groupName.uppercase(),
                    count = grouped[groupName]?.size ?: 0
                )
            )
        }
        return result
    }

    fun saveLastChannelId(channelId: String) {
        prefs.edit().putString(KEY_LAST_CHANNEL_ID, channelId).apply()
    }

    fun getLastChannelId(): String? = prefs.getString(KEY_LAST_CHANNEL_ID, null)

    fun saveVideoQualityMode(mode: Int) {
        prefs.edit().putInt(KEY_VIDEO_QUALITY_MODE, mode).apply()
    }

    fun getVideoQualityMode(): Int = prefs.getInt(KEY_VIDEO_QUALITY_MODE, VIDEO_QUALITY_AUTO)

    private fun isCacheFresh(): Boolean {
        if (!cacheFile.exists() || cacheFile.length() == 0L) return false
        val savedAt = prefs.getLong(KEY_CACHE_SAVED_MS, 0L)
        return (System.currentTimeMillis() - savedAt) in 0..CACHE_TTL_MS
    }

    private fun readBundledChannels(): List<Channel> {
        return try {
            appContext.assets.open(BUNDLED_PLAYLIST_ASSET).use { M3UParser.parse(it).channels }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun readCachedChannels(): List<Channel> {
        if (!cacheFile.exists() || cacheFile.length() == 0L) return emptyList()
        return try {
            FileInputStream(cacheFile).use { M3UParser.parse(it).channels }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fallbackOrError(message: String): LoadResult {
        val fallback = readCachedChannels().ifEmpty { readBundledChannels() }
        return if (fallback.isNotEmpty()) {
            LoadResult.Success(
                channels = fallback,
                fromCache = true,
                notice = "$message Menampilkan playlist lokal."
            )
        } else {
            LoadResult.Error(message = message)
        }
    }

    private fun buildHttpErrorMessage(code: Int): String = when (code) {
        403 -> "Akses ditolak server (HTTP 403). Server/Cloudflare membatasi permintaan ke URL playlist ini."
        404 -> "Tautan playlist tidak ditemukan (HTTP 404)."
        in 500..599 -> "Server playlist sedang bermasalah (HTTP $code)."
        else -> "Gagal memuat playlist (HTTP $code)."
    }

    companion object {
        private const val PREFS_NAME = "limfunk_tv_prefs"
        private const val KEY_CACHE_SAVED_MS = "playlist_cache_saved_ms"
        private const val KEY_LAST_CHANNEL_ID = "last_channel_id"
        private const val KEY_VIDEO_QUALITY_MODE = "video_quality_mode"
        private const val CACHE_FILE_NAME = "cached_playlist.m3u"
        private const val BUNDLED_PLAYLIST_ASSET = "playlist_fta.m3u"
        private const val CACHE_TTL_MS = 30 * 60 * 1000L

        const val VIDEO_QUALITY_AUTO = -1
        const val VIDEO_QUALITY_MAX = 0
    }
}
