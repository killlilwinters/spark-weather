package com.sparkweather.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class WeatherCacheDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION), DetailCacheStore {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        schemaStatements(0).forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        schemaStatements(oldVersion).forEach(db::execSQL)
    }

    override suspend fun read(key: String, kind: String): ByteArray? = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT payload FROM detail_cache WHERE cache_key = ? AND kind = ?",
            arrayOf(key, kind)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getBlob(0) else null }
    }

    override suspend fun readAll(key: String, kindPrefix: String): List<ByteArray> = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT payload FROM detail_cache WHERE cache_key = ? AND kind LIKE ? ORDER BY kind",
            arrayOf(key, "$kindPrefix%")
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getBlob(0)) }
        }
    }

    override suspend fun write(key: String, kind: String, payload: ByteArray, savedAtMs: Long) =
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("cache_key", key)
                put("kind", kind)
                put("payload", payload)
                put("saved_at_ms", savedAtMs)
            }
            writableDatabase.insertWithOnConflict("detail_cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            pruneStatements(savedAtMs).forEach(writableDatabase::execSQL)
        }

    suspend fun getSavedLocations(): List<SavedLocation> = withContext(Dispatchers.IO) {
        val list = ArrayList<SavedLocation>()
        readableDatabase.rawQuery(
            "SELECT payload_json FROM saved_locations ORDER BY sort_order ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val raw = cursor.getString(0)
                runCatching { json.decodeFromString(SavedLocation.serializer(), raw) }
                    .getOrNull()
                    ?.let(list::add)
            }
        }
        if (list.isEmpty()) {
            val defaults = DefaultLocations.initialList()
            defaults.forEach { upsertLocationLocked(it) }
            defaults
        } else {
            list
        }
    }

    suspend fun upsertLocation(location: SavedLocation) = withContext(Dispatchers.IO) {
        upsertLocationLocked(location)
    }

    private fun upsertLocationLocked(location: SavedLocation) {
        val values = ContentValues().apply {
            put("id", location.id)
            put("payload_json", json.encodeToString(SavedLocation.serializer(), location))
            put("sort_order", location.sortOrder)
        }
        writableDatabase.insertWithOnConflict(
            "saved_locations",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    /** Refreshes a saved place's details, keeping its position; does nothing if it was removed. */
    suspend fun updateLocation(location: SavedLocation) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.rawQuery("SELECT sort_order FROM saved_locations WHERE id = ?", arrayOf(location.id))
                .use { if (it.moveToFirst()) it.getInt(0) else null }
                ?.let { upsertLocationLocked(location.copy(sortOrder = it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Replaces the saved list, dropping the cached weather of places no longer in it. */
    suspend fun replaceLocations(locations: List<SavedLocation>) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("saved_locations", null, null)
            locations.forEachIndexed { index, location -> upsertLocationLocked(location.copy(sortOrder = index)) }
            db.execSQL("DELETE FROM weather_snapshots WHERE location_id NOT IN (SELECT id FROM saved_locations)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun getSnapshot(locationId: String): WeatherSnapshot? = withContext(Dispatchers.IO) {
        readSnapshot(readableDatabase, locationId)
    }

    private fun readSnapshot(db: SQLiteDatabase, locationId: String): WeatherSnapshot? = db.rawQuery(
        "SELECT payload_json FROM weather_snapshots WHERE location_id = ? LIMIT 1",
        arrayOf(locationId)
    ).use { cursor ->
        if (!cursor.moveToFirst()) return null
        runCatching {
            json.decodeFromString(WeatherSnapshot.serializer(), cursor.getString(0))
        }.getOrNull()
    }

    /** When the stored forecast was fetched, without reading the forecast itself. */
    suspend fun getFetchedAt(locationId: String): Long? = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT fetched_at_ms FROM weather_snapshots WHERE location_id = ? LIMIT 1",
            arrayOf(locationId)
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    /** Stores new weather and returns it as stored: with the waves of the same place that were there. */
    suspend fun saveSnapshot(snapshot: WeatherSnapshot): WeatherSnapshot = withContext(Dispatchers.IO) {
        inTransaction { db ->
            snapshot.withNewestWaves(readSnapshot(db, snapshot.location.id)?.waves).also(::writeSnapshot)
        }
    }

    /** Adds [waves] to the weather stored for a city, whoever has renewed that meanwhile. Nothing if it is gone. */
    suspend fun saveWaves(locationId: String, waves: WaveForecast) = withContext(Dispatchers.IO) {
        inTransaction { db ->
            val stored = readSnapshot(db, locationId) ?: return@inTransaction
            val next = stored.withNewestWaves(waves)
            if (next !== stored) writeSnapshot(next)
        }
    }

    private inline fun <T> inTransaction(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            return block(db).also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    private fun writeSnapshot(snapshot: WeatherSnapshot) {
        val values = ContentValues().apply {
            put("location_id", snapshot.location.id)
            put("payload_json", json.encodeToString(WeatherSnapshot.serializer(), snapshot))
            put("fetched_at_ms", snapshot.fetchedAtEpochMs)
        }
        writableDatabase.insertWithOnConflict(
            "weather_snapshots",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    companion object {
        private const val DB_NAME = "pixel_weather_cache.db"
        private const val DB_VERSION = 2

        @Volatile
        private var instance: WeatherCacheDatabase? = null

        /** The shared instance; separate helpers on one file can block each other's writes. */
        fun get(context: Context): WeatherCacheDatabase = instance ?: synchronized(this) {
            instance ?: WeatherCacheDatabase(context).also { instance = it }
        }
    }
}

/** The statements that bring a database at [fromVersion] (0: empty) up to date without losing rows. */
internal fun schemaStatements(fromVersion: Int): List<String> = buildList {
    if (fromVersion < 1) {
        add(
            """
            CREATE TABLE IF NOT EXISTS saved_locations (
                id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                sort_order INTEGER NOT NULL
            )
            """.trimIndent()
        )
        add(
            """
            CREATE TABLE IF NOT EXISTS weather_snapshots (
                location_id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                fetched_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
    if (fromVersion < 2) {
        add(
            """
            CREATE TABLE IF NOT EXISTS detail_cache (
                cache_key TEXT NOT NULL,
                kind TEXT NOT NULL,
                payload BLOB NOT NULL,
                saved_at_ms INTEGER NOT NULL,
                PRIMARY KEY (cache_key, kind)
            )
            """.trimIndent()
        )
    }
}

/** Drops week-old forecasts and keeps the climate history of the twelve most recently added places. */
internal fun pruneStatements(nowMs: Long): List<String> = listOf(
    "DELETE FROM detail_cache WHERE kind = 'detail' AND saved_at_ms < ${nowMs - 7 * 86_400_000L}",
    """
    DELETE FROM detail_cache WHERE cache_key IN (
        SELECT cache_key FROM detail_cache WHERE cache_key LIKE 'climate:%'
        GROUP BY cache_key ORDER BY MAX(saved_at_ms) DESC LIMIT -1 OFFSET 12
    )
    """.trimIndent()
)
