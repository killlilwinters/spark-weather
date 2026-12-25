package com.pixelweather.core.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenFreeMap vector tiles (OpenMapTiles schema, OpenStreetMap data), no key needed. Tiles are
 * immutable per weekly release and stay in an HTTP cache, so visited areas also work offline.
 */
class MapTileSource(context: Context) {
    private val directory = File(context.applicationContext.cacheDir, "map_tiles")
    private val client = OkHttpClient.Builder()
        .cache(Cache(File(directory, "http"), 64L * 1024 * 1024))
        .connectTimeout(8, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    private val templateFile = File(directory, "template.txt")
    private val templateLock = Mutex()
    private var template: String? = null

    /** The raw tile, or null when it is neither cached nor reachable. */
    suspend fun load(z: Int, x: Int, y: Int): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val url = template() ?: return@withContext null
            val request = Request.Builder()
                .url(url.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y"))
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> response.body?.bytes()
                    else -> {
                        Log.w(TAG, "Tile $z/$x/$y: HTTP ${response.code}")
                        // An old release has been removed: look the current one up again
                        if (response.code == 404) forgetTemplate()
                        null
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Tile $z/$x/$y: ${e.message}")
            null
        }
    }

    private suspend fun template(): String? = templateLock.withLock {
        template?.let { return it }
        val saved = templateFile.takeIf { it.exists() }?.readText()
        val fresh = saved != null && System.currentTimeMillis() - templateFile.lastModified() < MAX_TEMPLATE_AGE_MS
        val current = if (fresh) saved else fetchTemplate() ?: saved
        if (fresh || current != saved) template = current
        current
    }

    private suspend fun forgetTemplate() = templateLock.withLock {
        template = null
        templateFile.delete()
        Unit
    }

    private fun fetchTemplate(): String? = try {
        val request = Request.Builder().url(TILE_JSON).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val tiles = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject["tiles"]
            tiles?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.also {
                directory.mkdirs()
                templateFile.writeText(it)
                templateFile.setLastModified(System.currentTimeMillis())
            }
        }
    } catch (e: IOException) {
        Log.w(TAG, "Tile index: ${e.message}")
        null
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Tile index unreadable: ${e.message}")
        null
    }

    private companion object {
        const val TAG = "PixelWeatherMap"
        const val TILE_JSON = "https://tiles.openfreemap.org/planet"
        const val USER_AGENT = "PixelWeather-Android/0.2"
        const val MAX_TEMPLATE_AGE_MS = 3L * 24 * 3600 * 1000
    }
}
