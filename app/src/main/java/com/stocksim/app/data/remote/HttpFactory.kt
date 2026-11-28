package com.stocksim.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp client for every market-data request.
 *
 * All endpoints are https because the manifest keeps
 * android:usesCleartextTraffic=false (verified: https://qt.gtimg.cn works).
 * The client is intentionally a singleton: one connection pool for quote,
 * kline, search and fx calls, and the repository layer keeps the request
 * throttling so the client stays a dumb transport.
 */
object HttpFactory {

    /**
     * 统一桌面 Chrome UA。
     *
     * 第 6 轮实测：Yahoo chart 对外汇货币对（如 USDJPY=X）在移动 UA 下连续返回 429
     * （`Too Many Requests`，19 字节响应体），换桌面 UA + 3 秒间隔后全部 200。
     * 腾讯行情接口对桌面 UA 同样正常，因此全仓统一这一个 UA，避免两套客户端。
     */
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Safari/537.36"

    private const val CONNECT_TIMEOUT_SECONDS = 8L
    private const val READ_TIMEOUT_SECONDS = 10L
    private const val CALL_TIMEOUT_SECONDS = 15L

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "*/*")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .build()
            chain.proceed(request)
        }
        .build()

    /**
     * Raw response bytes. The caller decides the charset because Tencent quotes
     * are GBK while its JSON endpoints are UTF-8; see [GbkBody].
     */
    suspend fun getBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} ${response.message}")
            }
            response.body?.bytes() ?: throw IOException("响应体为空")
        }
    }

    /** Convenience for UTF-8 endpoints (kline/intraday/er-api). */
    suspend fun getText(url: String, charset: Charset = Charsets.UTF_8): String =
        String(getBytes(url), charset)
}
