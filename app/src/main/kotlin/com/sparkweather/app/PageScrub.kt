package com.sparkweather.app

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Changes the city with a finger that moves along the dots of the dock, as on the iPhone: to the
 * right goes on, to the left goes back. Each city is felt as a tick, and the pages glide after.
 */
@Stable
internal class PageScrub(
    private val pager: PagerState,
    private val scope: CoroutineScope,
    private val isCalm: () -> Boolean,
    private val onCity: () -> Unit
) {
    private val steps = ScrubSteps()
    private var isTouched = false
    private var slide: Job? = null

    /** The page the finger has gone to while the pages are still on their way; null at rest. */
    var goal by mutableStateOf<Int?>(null)
        private set

    /** The finger has changed the city: letting go is then no tap. */
    var hasMoved = false
        private set

    /** Where the pages are going, for what changes together with them. */
    val target: Int get() = goal ?: pager.targetPage

    fun touch(x: Float) {
        isTouched = true
        hasMoved = false
        steps.start(x, goal ?: pager.currentPage)
    }

    fun move(x: Float, stepPx: Float) {
        val before = steps.page
        val page = steps.move(x, stepPx, pager.pageCount - 1)
        if (page == before) return
        hasMoved = true
        goal = page
        onCity()
        if (slide?.isActive != true) slide = scope.launch { follow() }
    }

    fun release() {
        isTouched = false
        if (slide?.isActive != true) goal = null
        // The tap of this touch, if there is one, is heard in this frame. The next may come from
        // TalkBack, which lets no finger land first.
        scope.launch {
            withFrameNanos { }
            if (!isTouched) hasMoved = false
        }
    }

    /** One slide, however often the finger moves the goal meanwhile: the pages never lose their speed. */
    private suspend fun follow() {
        try {
            if (isCalm()) {
                var shown = -1
                while (goal != shown) {
                    shown = goal ?: return
                    pager.scrollToPage(shown)
                }
                return
            }
            // A finger on the pages themselves takes over
            pager.scroll(MutatePriority.UserInput) {
                val glide = PageGlide()
                var last = 0L
                do {
                    val reached = withFrameNanos { now ->
                        val seconds = if (last == 0L) FIRST_FRAME_S else ((now - last) / 1e9f).coerceAtMost(LONGEST_FRAME_S)
                        last = now
                        val pagePx = (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing).toFloat()
                        val page = goal ?: pager.currentPage
                        val left = page - pager.currentPage - pager.currentPageOffsetFraction
                        val step = glide.advance(left, seconds)
                        scrollBy(step * pagePx)
                        if (step == left) page else null
                    }
                    // The finger may have gone on since
                } while (reached == null || reached != goal)
            }
        } finally {
            goal = null
        }
    }

    companion object {
        /** A little more than from dot to dot, so that a resting thumb does not change the city. */
        val Step = 18.dp
        private const val FIRST_FRAME_S = 1f / 60f
        private const val LONGEST_FRAME_S = 0.05f
    }
}

/**
 * Which page a finger has moved to. Every step is counted from where the last one was made, so a
 * finger between two pages does not tremble from one to the other, and past the first or last page
 * nothing adds up: turning back counts at once.
 */
internal class ScrubSteps {
    private var from = 0f
    var page = 0
        private set

    fun start(x: Float, page: Int) {
        from = x
        this.page = page
    }

    fun move(x: Float, step: Float, last: Int): Int {
        while (x - from >= step && page < last) {
            page++
            from += step
        }
        while (from - x >= step && page > 0) {
            page--
            from -= step
        }
        if (page >= last && x > from || page <= 0 && x < from) from = x
        return page
    }
}

/** A critically damped spring towards a page that may change on the way. In pages and seconds. */
internal class PageGlide {
    private var speed = 0f

    /** How far to go in this frame, with [left] to go: all of it once there is nothing left to see. */
    fun advance(left: Float, seconds: Float): Float {
        val fade = exp(-RATE * seconds)
        // As the distance to the goal, which shrinks
        val push = -speed + RATE * left
        val after = (left + push * seconds) * fade
        speed = (speed + RATE * push * seconds) * fade
        if (abs(after) < THERE && abs(speed) < THERE * RATE) {
            speed = 0f
            return left
        }
        return left - after
    }

    private companion object {
        /** Most of the way in a fifth of a second, there in under half of one. */
        const val RATE = 17f
        const val THERE = 0.0008f
    }
}

@Composable
internal fun rememberPageScrub(pager: PagerState, isCalm: Boolean): PageScrub {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val calm by rememberUpdatedState(isCalm)
    return remember(pager, scope, view) {
        PageScrub(pager, scope, isCalm = { calm }) {
            view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) HapticFeedbackConstants.SEGMENT_TICK
                else HapticFeedbackConstants.CLOCK_TICK
            )
        }
    }
}

/** Only watches the finger: the glass below still gives way to it, and hears the tap. */
internal fun Modifier.scrubsPages(scrub: PageScrub): Modifier = pointerInput(scrub) {
    val step = PageScrub.Step.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        scrub.touch(down.position.x)
        try {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                scrub.move(change.position.x, step)
            }
        } finally {
            scrub.release()
        }
    }
}
