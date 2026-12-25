package com.sparkweather.app

import android.content.Context
import com.sparkweather.core.data.RefreshGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps how long the server said to wait, for the next start of the app. See [RefreshGate.resume]. */
internal object RequestHold {
    private const val FILE = "requests"
    private const val UNTIL = "held_until"

    /** Call from the main thread, before the first forecast is asked for. */
    suspend fun restore(context: Context) {
        val file = withContext(Dispatchers.IO) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).also { it.all }
        }
        RefreshGate.ofThisRun.resume(file.getLong(UNTIL, 0L), System.currentTimeMillis()) {
            file.edit().putLong(UNTIL, it).apply()
        }
    }
}
