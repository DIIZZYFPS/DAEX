package com.daex.android.framework.cards

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A route's bends, small enough to be saved with its card. */
object RouteShape {
    private const val POINTS = 64
    private const val NOWHERE = 1e-5
    private const val THOUSANDTHS = 1000

    /**
     * The x and y of its points in turn, rotated so that it goes from left to right, with the
     * distance between its ends as 1. `points` are longitudes and latitudes; null if it goes nowhere.
     */
    fun of(points: List<Pair<Double, Double>>): List<Float>? {
        val (startX, startY) = points.firstOrNull() ?: return null
        val narrow = cos(Math.toRadians(startY))
        val flat = points.map { (x, y) -> (x - startX) * narrow to startY - y }
        val (endX, endY) = flat.last()
        val far = hypot(endX, endY)
        val step = max(1.0, (flat.size - 1) / (POINTS - 1.0))
        return (0 until min(flat.size, POINTS))
            .map { flat[(it * step).roundToInt().coerceAtMost(flat.lastIndex)] }
            .flatMap { (x, y) -> listOf(x * endX + y * endY, y * endX - x * endY) }
            .takeIf { far > NOWHERE }
            ?.map { (it / (far * far) * THOUSANDTHS).roundToInt() / THOUSANDTHS.toFloat() }
    }
}
