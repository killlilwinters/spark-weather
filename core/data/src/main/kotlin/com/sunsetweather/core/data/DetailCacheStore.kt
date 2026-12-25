package com.sunsetweather.core.data

/** Opaque blobs by place and kind. Implemented by [WeatherCacheDatabase]. */
internal interface DetailCacheStore {
    suspend fun read(key: String, kind: String): ByteArray?
    suspend fun readAll(key: String, kindPrefix: String): List<ByteArray>
    suspend fun write(key: String, kind: String, payload: ByteArray, savedAtMs: Long)
}
