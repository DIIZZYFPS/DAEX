@file:Suppress("MagicNumber") // it is drawing: the numbers are places in the picture

package com.daex.android.ui.components

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The way from a to b in dots. It is drawn from left to right, whichever way it really goes, to
 * match the names under it; its bends are the real ones, if a little stretched.
 */
class RouteArt(private val width: Int, private val height: Int, path: List<Float>?, private val gait: Gait) {
    /** How one goes: an unbroken line, long steps, short steps, or nobody knows. */
    enum class Gait(val on: Int, val off: Int, val seconds: Float) {
        DRIVE(1, 0, 1.4f), BIKE(3, 2, 1.8f), WALK(1, 2, 2.4f), UNKNOWN(1, 4, 1.6f)
    }

    private val way: List<Pair<Int, Int>> = plot(path)

    /** When the pip has arrived and the ring around the end has faded. */
    val seconds = gait.seconds + RING_S

    /** `isSearching` while the way is still being looked up: the pip goes back and forth. */
    @Suppress("CyclomaticComplexMethod") // one branch per part of the picture
    fun draw(at: Float, isSearching: Boolean = false): Dots = Dots(width, height).apply {
        val rests = at >= seconds && !isSearching
        val share = if (isSearching) {
            1f - abs(at / gait.seconds % 2f - 1f)
        } else {
            ease((at / gait.seconds).coerceIn(0f, 1f))
        }
        val pip = (share * way.lastIndex).roundToInt()
        way.forEachIndexed { i, (x, y) ->
            if (i % (gait.on + gait.off) < gait.on) light(x, y, if (i <= pip && !isSearching) 2 else 1)
        }
        val (startX, startY) = way.first()
        for (dx in -1..1) for (dy in -1..1) light(startX + dx, startY + dy, 2)
        val (endX, endY) = way.last()
        // The end is open until one gets there.
        for (dx in -1..1) for (dy in -1..1) put(endX + dx, endY + dy, 0)
        ring(endX.toFloat(), endY.toFloat(), 2f, if (rests || pip == way.lastIndex) 3 else 2)
        if (!rests) {
            val (x, y) = way[pip]
            light(x, y, 3)
            listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1).forEach { (dx, dy) -> light(x + dx, y + dy, 3) }
        } else {
            light(endX, endY, 3)
        }
        val wave = (at - gait.seconds) / RING_S
        if (wave in 0f..1f && !isSearching && !rests) {
            ring(endX.toFloat(), endY.toFloat(), 2f + wave * 4f, if (wave < 0.5f) 2 else 1)
        }
    }

    /** The dots along the way, in order, as large as they fit. */
    private fun plot(path: List<Float>?): List<Pair<Int, Int>> {
        val points = path?.chunked(2)?.filter { it.size == 2 }?.takeIf { it.size > 1 }
            ?: listOf(listOf(0f, 0f), listOf(1f, 0f))
        val left = points.minOf { it[0] }
        val top = points.minOf { it[1] }
        val wide = max(points.maxOf { it[0] } - left, 0.001f)
        val high = max(points.maxOf { it[1] } - top, 0.001f)
        val roomX = (width - 1 - 2 * EDGE) / wide
        val scaleY = min(roomX, (height - 1 - 2 * EDGE) / high)
        val scaleX = min(roomX, scaleY * STRETCH)
        val fromX = (width - 1 - wide * scaleX) / 2
        val fromY = (height - 1 - high * scaleY) / 2
        val dots = points.map { (x, y) -> fromX + (x - left) * scaleX to fromY + (y - top) * scaleY }
        val way = mutableListOf<Pair<Int, Int>>()
        for (idx in 0 until dots.lastIndex) {
            val (ax, ay) = dots[idx]
            val (bx, by) = dots[idx + 1]
            val steps = max(abs(bx - ax), abs(by - ay)).roundToInt().coerceAtLeast(1)
            for (i in 0..steps) {
                val dot = (ax + (bx - ax) * i / steps).roundToInt() to (ay + (by - ay) * i / steps).roundToInt()
                if (way.lastOrNull() != dot) way += dot
            }
        }
        return way
    }

    private fun ease(p: Float) = p * p * (3 - 2 * p)

    companion object {
        private const val RING_S = 0.5f

        /** Room for the ends. */
        private const val EDGE = 4

        /** A winding route may be drawn this much wider than it is, or it would be tiny. */
        private const val STRETCH = 2f

        fun gait(mode: String?, isFound: Boolean): Gait = when {
            !isFound -> Gait.UNKNOWN
            mode == "walking" -> Gait.WALK
            mode == "bicycling" -> Gait.BIKE
            else -> Gait.DRIVE
        }
    }
}
