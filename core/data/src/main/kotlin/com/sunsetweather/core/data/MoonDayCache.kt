package com.sunsetweather.core.data

import com.sunsetweather.core.model.MoonDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReferenceArray

/** Every [MoonDay] in [days], computed once in the background and read lock-free while drawing. */
class MoonDayCache(private val astronomy: MoonAstronomy, val days: LongRange) {
    private val slots = AtomicReferenceArray<MoonDay?>((days.last - days.first + 1).toInt())

    operator fun get(epochDay: Long): MoonDay? =
        if (epochDay in days) slots.get((epochDay - days.first).toInt()) else null

    /**
     * Computes all missing days, always taking the one closest to [centre] next, so the days under
     * the user's finger come first wherever they jump to.
     */
    suspend fun fill(centre: () -> Long, onDayReady: (Long) -> Unit) = withContext(Dispatchers.Default) {
        while (true) {
            ensureActive()
            val epochDay = nearestMissing(centre().coerceIn(days)) ?: break
            slots.set((epochDay - days.first).toInt(), astronomy.day(LocalDate.ofEpochDay(epochDay)))
            onDayReady(epochDay)
        }
    }

    private fun nearestMissing(centre: Long): Long? {
        for (distance in 0L..(days.last - days.first)) {
            val after = centre + distance
            if (after in days && this[after] == null) return after
            val before = centre - distance
            if (before in days && this[before] == null) return before
        }
        return null
    }
}
