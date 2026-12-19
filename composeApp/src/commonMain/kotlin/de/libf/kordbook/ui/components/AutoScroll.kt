package de.libf.kordbook.ui.components

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Scrolls by [speed] px every 50 ms until cancelled.
 *
 * Scrolling by hand pauses it: a drag or fling cancels our scroll step, and once it has settled auto-scroll
 * carries on from the new position.
 */
suspend fun LazyListState.autoScroll(speed: () -> Float) {
    while (true) {
        delay(50)
        if (isScrollInProgress) continue
        try {
            scrollBy(speed())
        } catch (e: CancellationException) {
            // Only the step was cancelled by a user scroll; stop if we ourselves were cancelled.
            currentCoroutineContext().ensureActive()
        }
    }
}
