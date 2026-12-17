@file:Suppress("MagicNumber")

package com.daex.android.ui.icarus

import android.content.Context
import android.graphics.BitmapFactory
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

// The Icarus figure, ported from DAEX-Desk's TUI (tui/src/engine/figure.ts) so the phone and the
// terminal draw the same man. Particles are stippled from maps.png, which holds per pixel: tone (R),
// estimated depth (G) and body part (B / 6). Parts 1-6 are the body, 8-9 the wings, 20+ loose
// feathers.
//
// maps.png ships only in debug builds (app/src/debug/assets): its rights are unresolved
// (DAEX-Desk ADR-0005), which blocks distribution but not private builds. Without it, [load]
// returns null and the screen keeps its plain aura.

/** maps.png decoded: packed 0xRRGGBB per pixel. */
class IcarusMap(val w: Int, val h: Int, private val px: IntArray) {
    private fun at(x: Float, y: Float, shift: Int): Int {
        val xi = x.toInt().coerceIn(0, w - 1)
        val yi = y.toInt().coerceIn(0, h - 1)
        return (px[yi * w + xi] shr shift) and 0xFF
    }

    fun tone(x: Float, y: Float) = at(x, y, 16) / 255f
    fun depth(x: Float, y: Float) = at(x, y, 8) / 255f * 1.3f - 0.6f
    fun label(x: Float, y: Float) = (at(x, y, 0) / 6f).roundToInt()

    companion object {
        const val ASSET = "icarus/maps.png"

        fun load(context: Context): IcarusMap? = try {
            context.assets.open(ASSET).use { stream ->
                val options = BitmapFactory.Options().apply { inScaled = false }
                val bitmap = BitmapFactory.decodeStream(stream, null, options)
                    ?: return null
                val px = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                bitmap.recycle()
                IcarusMap(bitmap.width, bitmap.height, px)
            }
        } catch (_: java.io.IOException) {
            null
        }
    }
}

/** The same seeded generator as the TUI, so he is stippled the same way on every start. */
class IcarusRng(private var seed: Long) {
    fun next(): Float {
        seed = (seed * 16807L) % 2147483647L
        return (seed.toDouble() / 2147483647.0).toFloat()
    }
}

/** Interleaved gradient noise: a stable per-cell dither. */
internal fun ign(x: Int, y: Int): Float {
    val inner = (0.06711056 * x + 0.00583715 * y) % 1.0
    val v = 52.9829189 * inner
    return (v - kotlin.math.floor(v)).toFloat()
}

/** One stippling of the figure, as parallel arrays (thousands of dots, drawn every frame). */
@Suppress("LongParameterList")
class IcarusFigure(
    val n: Int,
    val x: FloatArray,
    val y: FloatArray,
    val z: FloatArray,
    val tone: FloatArray,
    val lit: FloatArray,
    val ord: FloatArray,
    val wg: FloatArray,
    val seed: FloatArray,
    val wing: BooleanArray,
    val label: IntArray,
    /** Loose feathers by feather: x, y, tone triples. */
    val feathers: List<FloatArray>
) {
    companion object {
        private const val FEATHER_COUNT = 13

        @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
        fun stipple(map: IcarusMap, step: Float, rng: IcarusRng): IcarusFigure {
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            val zs = ArrayList<Float>()
            val tones = ArrayList<Float>()
            val lits = ArrayList<Float>()
            val ords = ArrayList<Float>()
            val wgs = ArrayList<Float>()
            val seeds = ArrayList<Float>()
            val wings = ArrayList<Boolean>()
            val labels = ArrayList<Int>()
            val feathers = List(FEATHER_COUNT) { ArrayList<Float>() }

            var gy = 0
            var y = step / 2
            while (y < map.h) {
                var gx = 0
                var x = step / 2
                while (x < map.w) {
                    val px = x + (rng.next() - 0.5f) * step * 0.35f
                    val py = y + (rng.next() - 0.5f) * step * 0.35f
                    val l = map.label(px, py)
                    if (l != 0) {
                        var s = 0f
                        var mx = 0f
                        var cnt = 0
                        for (j in -1..1) for (i in -1..1) {
                            val a = x + i * step / 3
                            val b = y + j * step / 3
                            if (map.label(a, b) != l) continue
                            val v = map.tone(a, b)
                            s += v
                            cnt++
                            if (v > mx) mx = v
                        }
                        val tone = if (cnt > 0) (s / cnt) * 0.65f + mx * 0.35f else 0f
                        val z = map.depth(px, py)
                        val kept = tone * (if (l >= 20) 2.2f else 1.5f) >= 0.1f + ign(gx, gy) * 0.8f
                        if (kept && l >= 20) {
                            feathers.getOrNull(l - 20)?.apply {
                                add(px)
                                add(py)
                                add(tone)
                            }
                        } else if (kept) {
                            val e = 5f
                            fun g(a: Float, b: Float) = if (map.label(a, b) == l) map.depth(a, b) else z - 0.02f
                            val nx = (g(px - e, py) - g(px + e, py)) * 35
                            val ny = (g(px, py + e) - g(px, py - e)) * 35
                            val nl = kotlin.math.sqrt(nx * nx + ny * ny + 1)
                            val wgv = when (l) {
                                8 -> hypot(px - 365, py - 540) / 520
                                9 -> hypot(px - 480, py - 580) / 330
                                else -> 0f
                            }
                            val inside = intArrayOf(
                                map.label(px - 6, py),
                                map.label(px + 6, py),
                                map.label(px, py - 6),
                                map.label(px, py + 6)
                            ).all { it != 0 }
                            val edge = !inside
                            val ord = when {
                                l > 7 -> 0.48f + 0.38f * minOf(1f, wgv) + rng.next() * 0.04f
                                edge -> {
                                    val ang = (kotlin.math.atan2(py - 560, px - 340) / 6.2832f + 1.25f) % 1f
                                    0.02f + ang * 0.3f
                                }
                                else -> 0.26f + 0.28f * ((px * 0.7f + py * 0.5f) / (map.w * 0.7f + map.h * 0.5f)) +
                                    0.14f * (1 - tone) + rng.next() * 0.03f
                            }
                            xs += px
                            ys += py
                            zs += z
                            tones += tone
                            lits += max(0f, (nx / nl) * 0.28f + (ny / nl) * 0.86f + 0.42f / nl).pow(1.32f)
                            ords += ord
                            wgs += wgv
                            wings += (l == 8 || l == 9)
                            labels += l
                            seeds += rng.next() * 100
                        }
                    }
                    x += step
                    gx++
                }
                y += step
                gy++
            }
            return IcarusFigure(
                n = xs.size,
                x = xs.toFloatArray(), y = ys.toFloatArray(), z = zs.toFloatArray(),
                tone = tones.toFloatArray(), lit = lits.toFloatArray(), ord = ords.toFloatArray(),
                wg = wgs.toFloatArray(), seed = seeds.toFloatArray(), wing = wings.toBooleanArray(),
                label = labels.toIntArray(), feathers = feathers.map { it.toFloatArray() }
            )
        }
    }
}
