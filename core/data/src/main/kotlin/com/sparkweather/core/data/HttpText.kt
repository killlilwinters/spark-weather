package com.sparkweather.core.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A non-2xx answer from Open-Meteo. [code] 429 means a free-tier rate limit was reached. */
class OpenMeteoHttpException(
    val code: Int,
    message: String,
    /** The server's Retry-After, where it sent one. */
    val retryAfterMs: Long? = null
) : IOException(message)

internal fun interface HttpText {
    suspend fun get(url: HttpUrl): String
}

/**
 * After a 429 from a host, fails its requests without sending them for a while: a minute, hour or
 * day according to the limit named, doubling from a minute on repeats, at most a day.
 */
internal class BackoffHttpText(
    private val delegate: HttpText,
    private val clock: () -> Long
) : HttpText {
    private class Block(val untilMs: Long, val strikes: Int, val reason: String)

    private val blocks = ConcurrentHashMap<String, Block>()

    override suspend fun get(url: HttpUrl): String {
        val block = blocks[url.host]
        if (block != null && clock() < block.untilMs) throw OpenMeteoHttpException(429, block.reason)
        try {
            val body = delegate.get(url)
            // A parallel request answered in the meantime does not lift a block that is still running.
            blocks.computeIfPresent(url.host) { _, old -> old.takeIf { clock() < it.untilMs } }
            return body
        } catch (e: OpenMeteoHttpException) {
            if (e.code == 429) blocks.compute(url.host) { _, old -> nextBlock(old, e.message.orEmpty()) }
            throw e
        }
    }

    private fun nextBlock(old: Block?, reason: String): Block {
        val now = clock()
        // Parallel requests rejected together count as one strike.
        if (old != null && now < old.untilMs) return old
        val strikes = (old?.strikes ?: 0) + 1
        val named = when {
            reason.contains("daily", ignoreCase = true) -> DAY_MS
            reason.contains("hourly", ignoreCase = true) -> 60 * MINUTE_MS
            else -> MINUTE_MS
        }
        val growing = MINUTE_MS shl minOf(strikes - 1, 11)
        return Block(now + maxOf(named, growing).coerceAtMost(DAY_MS), strikes, reason)
    }

    private companion object {
        const val MINUTE_MS = 60_000L
        const val DAY_MS = 86_400_000L
    }
}

/**
 * Cancellable GET with the app's generic User-Agent. The archive may take over half a minute to read
 * old years the first time, so it gets far longer than the forecast hosts, which should give way to
 * cached data quickly.
 */
internal class OkHttpText : HttpText {
    private val quick = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()
    private val archive = quick.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    override suspend fun get(url: HttpUrl): String = suspendCancellableCoroutine { continuation ->
        val client = if (url.host.startsWith("archive-api.")) archive else quick
        val call = client.newCall(
            Request.Builder().url(url).header("User-Agent", OpenMeteoClient.USER_AGENT).build()
        )
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use { it.body?.string().orEmpty() }
                    if (!response.isSuccessful) {
                        throw openMeteoError(response.code, url.host, body, response.header("Retry-After"))
                    }
                    continuation.resume(body)
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }

}

/** Keeps the server's reason and the host, but not the query with its coordinates. */
internal fun openMeteoError(code: Int, host: String, body: String, retryAfter: String?): OpenMeteoHttpException {
    val reason = runCatching {
        Json.parseToJsonElement(body).jsonObject["reason"]?.jsonPrimitive?.content
    }.getOrNull()
    val what = if (code == 429) "rate limit reached" else "request failed"
    return OpenMeteoHttpException(
        code,
        "Open-Meteo $what (HTTP $code, $host)" + reason?.let { ": $it" }.orEmpty(),
        retryAfterMs(retryAfter, System.currentTimeMillis())
    )
}
