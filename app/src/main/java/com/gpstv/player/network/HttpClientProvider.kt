package com.gpstv.player.network

import com.gpstv.player.BuildConfig
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Penyedia OkHttpClient bersama untuk pengambilan playlist M3U dan pemutaran stream Media3.
 * Menggunakan redirect HTTP/HTTPS otomatis, gzip transparan (bawaan OkHttp),
 * fallback DoH, serta identitas User-Agent asli LimFunk TV.
 */
object HttpClientProvider {

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(DohDns())
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .connectionSpecs(
                listOf(
                    ConnectionSpec.MODERN_TLS,
                    ConnectionSpec.COMPATIBLE_TLS,
                    ConnectionSpec.CLEARTEXT
                )
            )
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                if (original.header("User-Agent").isNullOrBlank()) {
                    builder.header("User-Agent", BuildConfig.APP_USER_AGENT)
                }
                if (original.header("Accept").isNullOrBlank()) {
                    builder.header("Accept", "*/*")
                }
                chain.proceed(builder.build())
            }
            .build()
    }
}
