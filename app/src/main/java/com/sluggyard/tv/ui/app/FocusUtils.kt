package com.sluggyard.tv.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A plain `requestFocus()` silently no-ops if the target hasn't been placed by the LazyColumn/
 * layout pass yet -- a fixed `delay()` before calling it is a race, not a fix. Retrying across a
 * few frames lets the request land on whichever frame the target actually becomes focusable.
 */
suspend fun FocusRequester.requestFocusReliably(retries: Int = 5): Boolean {
    repeat(retries.coerceAtLeast(1)) { attempt ->
        val focused = runCatching { requestFocus() }.getOrDefault(false)
        if (focused) return true
        if (attempt < retries - 1) withFrameNanos { }
    }
    return false
}

/**
 * Declare explicit vertical focus exits for TV shelves.
 *
 * LazyRow index 0 is especially prone to broken geometric Up/Down search; every poster index must
 * own the same row-level [up]/[down] targets (or [FocusRequester.Cancel] when a key handler owns
 * the move) rather than only wiring the first card.
 */
fun Modifier.verticalFocusExits(
    up: FocusRequester? = null,
    down: FocusRequester? = null,
): Modifier = focusProperties {
    this.up = up ?: FocusRequester.Cancel
    this.down = down ?: FocusRequester.Cancel
}

/**
 * Stop horizontal D-pad from leaving a poster shelf into the floating header/nav.
 * First card cancels Left; last card cancels Right.
 */
fun Modifier.horizontalFocusBounds(
    lockLeft: Boolean = false,
    lockRight: Boolean = false,
): Modifier {
    if (!lockLeft && !lockRight) return this
    return focusProperties {
        if (lockLeft) left = FocusRequester.Cancel
        if (lockRight) right = FocusRequester.Cancel
    }
}

/**
 * OK taps, holding OK (or Menu) opens options. D-pad center does not reliably produce a long click
 * through clickable(), so the hold is timed here and the trailing key-up is swallowed.
 */
fun Modifier.selectOrHold(onSelect: () -> Unit, onHold: () -> Unit): Modifier = composed {
    val scope = rememberCoroutineScope()
    val currentSelect by rememberUpdatedState(onSelect)
    val currentHold by rememberUpdatedState(onHold)
    val hold = remember { HoldState() }
    onPreviewKeyEvent { event ->
        val isSelect = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        when {
            event.key == Key.Menu && event.type == KeyEventType.KeyDown -> {
                currentHold()
                true
            }
            !isSelect -> false
            event.type == KeyEventType.KeyDown -> {
                // Only the first key-down of a press counts. The key-up of a press that opened a
                // dialog lands in that dialog, so a leftover job must not block the next press.
                if (event.nativeKeyEvent.repeatCount == 0) {
                    hold.job?.cancel()
                    hold.fired = false
                    hold.job = scope.launch {
                        delay(650)
                        hold.fired = true
                        currentHold()
                    }
                }
                true
            }
            event.type == KeyEventType.KeyUp -> {
                // A key-up without our key-down belongs to the screen that was here before.
                val pressedHere = hold.job != null
                hold.job?.cancel()
                hold.job = null
                if (pressedHere && !hold.fired) currentSelect()
                true
            }
            else -> false
        }
    }
}

private class HoldState {
    var job: Job? = null
    var fired = false
}
