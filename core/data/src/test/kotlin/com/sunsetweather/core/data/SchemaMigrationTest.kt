package com.sunsetweather.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/** Runs the real schema statements on a desktop SQLite. */
class SchemaMigrationTest {
    private fun database(test: (Connection) -> Unit) {
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite::memory:").use(test)
    }

    private fun Connection.run(statements: List<String>) =
        createStatement().use { statement -> statements.forEach { statement.execute(it) } }

    private fun Connection.strings(query: String): List<String> = createStatement().use { statement ->
        statement.executeQuery(query).use { rows -> buildList { while (rows.next()) add(rows.getString(1)) } }
    }

    @Test
    fun upgradingFromVersionOneKeepsSavedCities() = database { db ->
        db.run(schemaStatements(0).filterNot { "detail_cache" in it })
        db.run(listOf("INSERT INTO saved_locations VALUES ('kyiv_ua', '{}', 1)"))

        db.run(schemaStatements(1))

        assertEquals(listOf("kyiv_ua"), db.strings("SELECT id FROM saved_locations"))
        assertEquals(emptyList<String>(), db.strings("SELECT kind FROM detail_cache"))
    }

    @Test
    fun pruningDropsOldForecastsAndTheOldestPlaces() = database { db ->
        db.run(schemaStatements(0))
        val now = 30L * 86_400_000
        fun insert(key: String, kind: String, at: Long) =
            db.run(listOf("INSERT INTO detail_cache VALUES ('$key', '$kind', x'00', $at)"))
        insert("forecast:old", "detail", now - 8 * 86_400_000L)
        insert("forecast:new", "detail", now - 1000)
        for (i in 1..14) insert("climate:$i", "history:1970", i.toLong())

        db.run(pruneStatements(now))

        assertEquals(listOf("forecast:new"), db.strings("SELECT cache_key FROM detail_cache WHERE kind = 'detail'"))
        assertEquals(
            (3..14).map { "climate:$it" }.sorted(),
            db.strings("SELECT cache_key FROM detail_cache WHERE kind != 'detail' ORDER BY cache_key")
        )
    }
}
