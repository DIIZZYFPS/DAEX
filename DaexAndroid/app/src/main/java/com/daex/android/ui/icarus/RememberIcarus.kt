package com.daex.android.ui.icarus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Screen pixels between neighbouring dots of the figure. */
const val ICARUS_DOT_DP = 1.9f

private const val FRAME_SECONDS = 1f / 60
private const val NANOS_PER_SECOND = 1e9f

/** A long pause (app switch) resumes him where he was instead of jumping ahead. */
private const val MAX_STEP_SECONDS = 0.1f

/**
 * Icarus for this screen, or null while loading and in builds without maps.png (release).
 * The figure is stippled once off the main thread; while [running], he moves every frame.
 */
@Composable
fun rememberIcarusArt(running: Boolean): IcarusArt? {
    val context = LocalContext.current.applicationContext
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val widthPx = with(density) { config.screenWidthDp * this.density }
    val heightPx = with(density) { config.screenHeightDp * this.density }
    val dotPx = ICARUS_DOT_DP * density.density

    val art by produceState<IcarusArt?>(initialValue = null, widthPx, heightPx) {
        value = withContext(Dispatchers.Default) {
            IcarusMap.load(context)?.let { map ->
                IcarusArt(map).also { it.prepare(it.stepFor(widthPx, heightPx, dotPx)) }
            }
        }
    }

    LaunchedEffect(art, running) {
        val a = art ?: return@LaunchedEffect
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val elapsed = (now - last) / NANOS_PER_SECOND
                val dt = if (last == 0L) FRAME_SECONDS else elapsed.coerceAtMost(MAX_STEP_SECONDS)
                last = now
                a.update(dt)
            }
        }
    }
    return art
}
