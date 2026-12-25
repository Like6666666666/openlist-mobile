package com.like666.openlistmobile.data

import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Caches one OkHttpClient per server / TLS mode / timeout. */
object ApiClient {
    private data class Key(val serverId: String, val insecure: Boolean, val readSec: Long)
    private val clients = ConcurrentHashMap<Key, OkHttpClient>()

    @Volatile
    private var insecureClient: OkHttpClient? = null

    fun httpFor(server: ServerConfig, readTimeoutSec: Long = 60): OkHttpClient =
        clients.getOrPut(Key(server.id, server.insecureTls, readTimeoutSec)) {
            build(server.insecureTls, readTimeoutSec)
        }

    private fun build(insecure: Boolean, readSec: Long): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(if (readSec <= 0) 0 else readSec, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
        if (insecure) {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ctx = SSLContext.getInstance("TLS")
            ctx.init(null, arrayOf(trustAll), SecureRandom())
            builder.sslSocketFactory(ctx.socketFactory, trustAll)
            builder.hostnameVerifier { _, _ -> true }
        }
        return builder.build()
    }
}