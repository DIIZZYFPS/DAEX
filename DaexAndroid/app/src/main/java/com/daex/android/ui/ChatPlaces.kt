package com.daex.android.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.daex.android.ui.components.LocalTick
import com.daex.android.ui.components.Place
import com.daex.android.ui.components.settle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val FAR_ENOUGH = 0.3f
private const val FLING_DP = 500f
private const val DIMMED = 0.5f

/**
 * Where a swipe that was let go ends. [position] is 0 at the phone and 1 at the desk, which is to
 * its right; [velocity] is the finger's, so a fling to the left goes to the desk.
 */
internal fun swipeEnds(from: Place, position: Float, velocity: Float, fling: Float): Place = when {
    velocity < -fling -> Place.DESK
    velocity > fling -> Place.PHONE
    abs(position - from.ordinal) > FAR_ENOUGH -> from.other
    else -> from
}

/**
 * Where between the two chats the screen is. It only ever heads for the place it is told, so
 * however fast that changes, it ends where the rest of the app says it is.
 */
@Stable
private class PlacesState(start: Place, private val scope: CoroutineScope) {
    var position by mutableFloatStateOf(start.ordinal.toFloat())
        private set
    var width = 0f
    private var heading: Place? = start
    private var held = false
    private var job: Job? = null

    /** A finger has it: nothing else moves it until [release]. */
    fun grab() {
        job?.cancel()
        held = true
        heading = null
    }

    fun release(to: Place, velocity: Float) {
        held = false
        goTo(to, velocity)
    }

    fun drag(by: Float) {
        if (width > 0f) position = (position - by / width).coerceIn(0f, 1f)
    }

    fun goTo(place: Place, velocity: Float = 0f) {
        // While it's held, letting go decides; on its way there already, it may have a swipe's speed.
        if (held || heading == place) return
        job?.cancel()
        heading = place
        job = scope.launch {
            val speed = if (width > 0f) -velocity / width else 0f
            animate(position, place.ordinal.toFloat(), speed, settle()) { at, _ -> position = at.coerceIn(0f, 1f) }
        }
    }

    /** How far a chat is from the middle of the screen, in screens. */
    fun away(place: Place): Float = place.ordinal - position
}

/**
 * The phone's chat with the desktop's to its right. A swipe follows the finger from one to the
 * other; choosing the place elsewhere (the sidebar, back) slides there the same way.
 */
@Composable
fun ChatPlaces(place: Place, onPlace: (Place) -> Unit, canSwipe: Boolean, content: @Composable (Place) -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember { PlacesState(place, scope) }
    val saved = rememberSaveableStateHolder()
    val chosen by rememberUpdatedState(place)
    val focus = LocalFocusManager.current
    val tick = LocalTick.current
    val fling = with(LocalDensity.current) { FLING_DP.dp.toPx() }
    LaunchedEffect(place) { state.goTo(place) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { state.width = it.width.toFloat() }
            .draggable(
                state = rememberDraggableState(state::drag),
                orientation = Orientation.Horizontal,
                enabled = canSwipe,
                onDragStarted = {
                    focus.clearFocus()
                    state.grab()
                },
                onDragStopped = { velocity ->
                    val end = swipeEnds(chosen, state.position, velocity, fling)
                    if (end != chosen) tick()
                    state.release(end, velocity)
                    onPlace(end)
                }
            )
    ) {
        Place.entries.forEach { each ->
            val onScreen by remember { derivedStateOf { abs(state.away(each)) < 1f } }
            if (!onScreen) return@forEach
            key(each) {
                saved.SaveableStateProvider(each) {
                    Box(
                        Modifier.graphicsLayer {
                            val away = state.away(each)
                            translationX = away * size.width
                            alpha = 1f - DIMMED * abs(away).coerceIn(0f, 1f)
                        }
                    ) { content(each) }
                }
            }
        }
    }
}
