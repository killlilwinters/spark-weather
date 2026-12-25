package com.pixelweather.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.pixelweather.core.model.DefaultLocations
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.WeatherSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class WeatherCacheDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS saved_locations (
                id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                sort_order INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS weather_snapshots (
                location_id TEXT PRIMARY KEY,
                payload_json TEXT NOT NULL,
                fetched_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS saved_locations")
        db.execSQL("DROP TABLE IF EXISTS weather_snapshots")
        onCreate(db)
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

    suspend fun deleteLocation(id: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete("saved_locations", "id = ?", arrayOf(id))
        writableDatabase.delete("weather_snapshots", "location_id = ?", arrayOf(id))
    }

    suspend fun getSnapshot(locationId: String): WeatherSnapshot? = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT payload_json FROM weather_snapshots WHERE location_id = ? LIMIT 1",
            arrayOf(locationId)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return@withContext null
            runCatching {
                json.decodeFromString(WeatherSnapshot.serializer(), cursor.getString(0))
            }.getOrNull()
        }
    }

    suspend fun saveSnapshot(snapshot: WeatherSnapshot) = withContext(Dispatchers.IO) {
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
        private const val DB_VERSION = 1
    }
}
