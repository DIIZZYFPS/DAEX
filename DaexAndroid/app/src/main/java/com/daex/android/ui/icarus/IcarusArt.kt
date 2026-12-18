@file:Suppress("MagicNumber")

package com.daex.android.ui.icarus

import android.graphics.Paint
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

// Icarus falling, ported from DAEX-Desk's TUI (tui/src/engine/art.ts): the pen draws him, he
// joins the fall, and his moods follow what the app is doing. Working makes him fall faster and
// his wing tips burn into embers; overexposure (context pressure, errors) lights him from above
// in the scheme's burn colour; speech ripples through him. Left out from the TUI: the silhouette
// occlusion pass and the tracking brackets.

/** What is true right now
the art eases toward it. */
data class IcarusMood(
    val working: Boolean = false,
    val burn: Float = 0f,
    val voice: Boolean = false
)

/** How far each layer slides at full tilt, in dp: nearer layers travel further. */
private const val BODY_SHIFT_DP = 18f
private const val AIR_FAR_DP = 5f
private const val AIR_NEAR_DP = 34f
private const val FEATHER_SHIFT_DP = 16f

/** Accelerometer change (m/s²) that counts as a strong tilt. */
private const val TILT_RANGE = 3.5f

private fun ss(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

@Suppress("MagicNumber", "TooManyFunctions")
class IcarusArt(private val map: IcarusMap) {
    /** Bumped every frame, read in the draw phase so only drawing reruns. */
    val frame = mutableLongStateOf(0L)

    var mood = IcarusMood()

    private var t = (System.currentTimeMillis() / 1000.0 % 21600).toFloat()
    private var mt = 0f
    private var drift = t
    private var air = 0f
    private var gust = 0f
    private var burn = 0f
    private var infer = 0f
    private var volume = 0f
    private var fallK = 1f
    private var draw = 0f
    private var fallAmt = 0f
    private val drawSecs = 2.6f

    // Parallax: the raw accelerometer reading, the pose the phone is usually held in, and the
    // eased difference between them (-1..1, positive right and down).
    private var rawX = Float.NaN
    private var rawY = Float.NaN
    private var restX = 0f
    private var restY = 0f
    private var lookX = 0f
    private var lookY = 0f

    private val air4: List<FloatArray>
    private val shed: List<FloatArray> // src, x, y0, v, s, ph
    private val figureRng = IcarusRng(9001)
    private var figure: IcarusFigure? = null
    private var figureStep = 0f

    // Colour buckets: lightness levels x heat levels, each drawn with one drawPoints call.
    private val levels = 12
    private val heats = 3
    private val buckets = Array(levels * heats) { FloatArrayBuilder() }
    private val paints = Array(levels * heats) {
        Paint().apply {
            isAntiAlias = true
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
    }

    init {
        val rng = IcarusRng(4411)
        air4 = List(130) {
            val x = rng.next()
            val y = rng.next()
            val depth = Math.pow(rng.next().toDouble(), 1.6).toFloat()
            floatArrayOf(x, y, depth, 0.6f + rng.next() * 0.8f)
        }
        val src = intArrayOf(2, 4, 5, 11, 12, 3, 9, 1)
        shed = List(24) { i ->
            floatArrayOf(
                src[i % 8].toFloat(), rng.next() * 760 - 10, rng.next(), 0.05f + rng.next() * 0.06f,
                0.5f + rng.next() * 0.6f, rng.next() * 6.28f
            )
        }
    }

    /** Builds (or reuses) the stippling for a figure scale. Call it off the main thread first. */
    fun prepare(stepMapPx: Float): IcarusFigure {
        val step = stepMapPx.coerceIn(2.4f, 4.5f)
        val cached = figure
        if (cached != null && abs(figureStep - step) < 0.35f) return cached
        return IcarusFigure.stipple(map, step, figureRng).also {
            figure = it
            figureStep = step
        }
    }

    /** Feeds the accelerometer's x and y. Only changes from the resting pose move him. */
    fun tilt(x: Float, y: Float) {
        if (rawX.isNaN()) {
            restX = x
            restY = y
        }
        rawX = x
        rawY = y
    }

    fun update(dt: Float, rush: Float = 0f) {
        if (draw < 1f) {
            draw = min(1f, draw + dt / drawSecs)
        } else if (fallAmt < 1f) {
            fallAmt = min(1f, fallAmt + dt / 1.6f)
        }
        fun e(k: Float) = 1 - exp(-dt * k)
        burn += (mood.burn - burn) * e(3f)
        infer += ((if (mood.working) 1f else 0f) - infer) * e(4f)
        volume += ((if (mood.voice) 1f else 0f) - volume) * e(4f)
        fallK += (1f - fallK) * e(3f)
        if (!rawX.isNaN()) {
            // slides toward the low side, like the aura; a pose that is held becomes the new rest
            lookX += (tanh((restX - rawX) / TILT_RANGE) - lookX) * e(7f)
            lookY += (tanh((rawY - restY) / TILT_RANGE) - lookY) * e(7f)
            restX += (rawX - restX) * e(0.25f)
            restY += (rawY - restY) * e(0.25f)
        }
        t += dt
        mt += dt
        drift += dt * fallAmt * (1 + infer * 1.1f)
        // a plunge about every six seconds
        val beat = (mt * 0.16f) % 1f
        val g = if (fallAmt == 1f) ss(0.56f, 0.64f, beat) * (1 - ss(0.68f, 0.94f, beat)) else 0f
        gust += (g - gust) * e(9f)
        air += dt * fallAmt * (1 + infer * 1.2f + gust * 1.6f + rush * 7)
        frame.longValue++
    }

    private class Pose(val x: Float, val y: Float, val s: Float)

    private fun pose(w: Float, h: Float) = Pose(w * 0.53f, h * 0.5f, min(h / 775f, w / 690f) * 0.88f)

    /** Map-pixel scale for a stipple spacing of [dotPx] screen pixels at this size. */
    fun stepFor(w: Float, h: Float, dotPx: Float) = dotPx / pose(w, h).s

    /**
     * Draws him into [scope]. [ramp] is the scheme's ramp as shown (reversed in light mode),
     * [burnColor] the scheme's burn, [alpha] his overall presence.
     */
    @Suppress("LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")
    fun draw(scope: DrawScope, ramp: List<Color>, burnColor: Color, alpha: Float, dotPx: Float) {
        val fig = figure ?: return
        if (alpha < 0.01f || ramp.size < 4) return
        val w = scope.size.width
        val h = scope.size.height
        val dp = dotPx / ICARUS_DOT_DP
        val p = pose(w, h).let {
            Pose(it.x + lookX * BODY_SHIFT_DP * dp, it.y + lookY * BODY_SHIFT_DP * dp, it.s)
        }
        buckets.forEach { it.clear() }

        val f = fallAmt * fallK
        val sway = sin(drift * 0.53f) * 12 * f
        val bob = sin(t * 0.72f) * 13 * fallAmt + gust * 34
        val roll = sin(drift * 0.44f) * 0.04f * fallAmt + sin(drift * 0.37f) * 0.06f * f
        val yaw = sin(drift * 0.11f) * 0.24f * fallAmt - lookX * 0.2f
        val pitch = lookY * 0.2f // his near parts slide further than his far ones
        val cr = cos(roll)
        val sr = sin(roll)
        val cy = cos(yaw)
        val sy = sin(yaw)
        val out = FloatArray(2)

        // limbs lag behind the back; a plunge throws the wings up
        fun go(mx: Float, my: Float, mz: Float, wing: Boolean) {
            var x = mx - 358
            var y = my - 437
            val r = hypot(mx - 414, my - 553) / 352
            val k = ss(0.18f, 1.2f, r) * f
            val q = t * 2.1f - r * 4.2f
            x += k * (sin(q * 0.8f) * 5.6f - gust * sign(mx - 414) * (if (wing) 26 else 9))
            y -= k * (sin(q) * (if (wing) 8 else 5) + gust * (if (wing) 42 else 21))
            val z = mz * 352 + k * cos(q * 0.7f) * 10
            val a = x * cr + y * sr
            val b = y * cr - x * sr
            val persp = 1300f / (1300f - (z * cy + a * sy))
            out[0] = p.x + ((a * cy - z * sy) * persp + sway) * p.s
            out[1] = p.y + ((b + z * pitch) * persp + bob) * p.s
        }

        fun dot(x: Float, y: Float, l: Float, heat: Float = 0f) {
            val inside = x >= 0 && y >= 0 && x < w && y < h
            if (!inside) return
            val q = (l * 0.76f).coerceIn(0f, 0.999f)
            val lv = (q * levels).toInt().coerceIn(0, levels - 1)
            val hv = (heat * heats).toInt().coerceIn(0, heats - 1)
            buckets[hv * levels + lv].add(x, y)
        }

        // the air rushing up past him: the camera falls with him
        if (fallAmt > 0.15f) {
            val m = AIR_NEAR_DP * dp // spread past the edges, so sliding never bares one
            for (a in air4) {
                val shift = (AIR_FAR_DP + (AIR_NEAR_DP - AIR_FAR_DP) * a[2]) * dp
                val xx = a[0] * (w + 2 * m) - m + lookX * shift
                val yy = (1 - (((a[1] + air * a[3] * (0.03f + a[2] * 0.09f)) % 1f + 1f) % 1f)) *
                    (h * 1.1f + 2 * m) - m + lookY * shift
                val n = (1 + (a[2] * 4 + gust * 6 * (0.4f + a[2])) * a[3]).toInt()
                for (k in 0 until n) {
                    val l = fallAmt * (0.1f + a[2] * 0.13f) * (1 - k.toFloat() / n) * 1.6f
                    dot(xx, yy + k * dotPx, l)
                }
            }
        }

        val voice = volume * abs(sin(t * 5.1f) * sin(t * 2.3f + 1))
        for (i in 0 until fig.n) {
            if (fig.ord[i] > draw) continue
            val wing = fig.wing[i]
            val tone = fig.tone[i]
            var l = tone * (if (wing) 0.5f else 0.72f) + tone * fig.lit[i] * (if (wing) 0.62f else 1.12f) +
                (if (wing) 0.12f + 0.2f * tone else 0f)
            var heat = 0f
            go(fig.x[i], fig.y[i], fig.z[i], wing)
            var x = out[0]
            var y = out[1]
            if (wing) {
                val k = fig.wg[i]
                x += sin(t * (3.6f + infer * 2) + k * 6) * 7 * k * p.s * fallAmt
                // the wing tips burn and come apart as embers; more so when he is working, or overexposed
                val nn = sin(fig.x[i] * 0.05f + cos(fig.y[i] * 0.06f + t * 0.5f)) * 0.5f +
                    cos(fig.y[i] * 0.07f - t * 0.4f) * 0.35f
                val e = (k + nn * 0.18f - 0.93f + burn * 0.22f + infer * 0.08f - (1 - fallAmt)) * 1.7f
                if (e > 0) {
                    val sd = fig.seed[i]
                    x += sin(sd + t) * 50 * e * p.s
                    y -= (70 + 60 * sin(sd * 3 + t * 0.7f)) * e * p.s
                    l = 0.44f + 0.4f * sin(t * 6 + sd)
                    heat = burn * 0.7f
                }
            }
            if (burn > 0.02f) {
                // overexposure: lit from above
                val c = ss(-0.1f, 0.92f, ((437 - fig.y[i]) / 352) * 0.78f + fig.lit[i] * 0.52f) * burn
                l += c * 1.5f
                heat = maxOf(heat, c)
            }
            if (voice > 0.01f) {
                l *= 1 + voice * 0.9f * maxOf(0f, sin(hypot(fig.x[i] - 414, fig.y[i] - 553) * 0.031f - t * 12))
            }
            if (draw < 1) l += maxOf(0f, 1 - (draw - fig.ord[i]) * 22) * 0.8f // brightest where the pen just touched
            dot(x, y, l, heat)
            // sparks lifting off him
            val sd = fig.seed[i]
            if (f > 0.4f && sd < 3 + gust * 5) {
                val a = (t * 0.42f + sd * 7.13f) % 1f
                dot(x + sin(sd + t) * 40 * a * p.s, y - (a * a * 120 + a * 28) * p.s, (1 - a) * 0.4f)
            }
        }

        // loose feathers, decoupled from the body, tumble upward
        shed.forEachIndexed { i, sf ->
            if (draw < 1 && i >= 8) return@forEachIndexed
            val u = (sf[2] + drift * sf[3]) % 1f
            val src = fig.feathers.getOrNull(sf[0].toInt()) ?: return@forEachIndexed
            val fade = ss(0f, 0.1f, u) * (1 - ss(0.86f, 1f, u)) * ss(0.2f, 1f, fallAmt)
            if (fade < 0.02f || src.isEmpty()) return@forEachIndexed
            var mx = 0f
            var my = 0f
            val cnt = src.size / 3
            for (k in 0 until cnt) {
                mx += src[k * 3]
                my += src[k * 3 + 1]
            }
            mx /= cnt
            my /= cnt
            val a = sin(t * 0.6f + sf[5]) * 0.8f
            val ca = cos(a)
            val sa = sin(a)
            val ro = 0.35f + 0.65f * abs(sin(t * 0.8f + sf[5]))
            val near = FEATHER_SHIFT_DP * sf[4] * dp // on top of the body's: they float in front
            val stride = if (sf[4] < 0.8f) 2 else 1
            var k = 0
            while (k < cnt) {
                val fx = (src[k * 3] - mx) * sf[4]
                val fy = (src[k * 3 + 1] - my) * sf[4] * ro
                val px = p.x + (sf[1] - 358 + sin(t * 0.5f + sf[5]) * 26 + fx * ca - fy * sa) * p.s + lookX * near
                val py = p.y + (470 - u * 900 + fx * sa + fy * ca) * p.s + lookY * near
                dot(px, py, (0.25f + 0.5f * src[k * 3 + 2]) * fade)
                k += stride
            }
        }
        // while he is being drawn, his feathers hang where they grew; then they fall away
        if (draw < 1 || fallAmt < 1) {
            fig.feathers.forEachIndexed { i, src ->
                if (draw < 1 && draw <= 0.8f + i * 0.0125f) return@forEachIndexed
                val drop = if (draw < 1) 0f else fallAmt * fallAmt * 160
                val fade = if (draw < 1) 1f else 1 - fallAmt
                for (k in 0 until src.size / 3) {
                    val fx = p.x + (src[k * 3] - 358) * p.s
                    val fy = p.y + (src[k * 3 + 1] - 437 - drop) * p.s
                    dot(fx, fy, (0.25f + 0.5f * src[k * 3 + 2]) * fade)
                }
            }
        }

        // colour along the ramp, warmed toward the burn colour by heat
        scope.drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (hv in 0 until heats) for (lv in 0 until levels) {
                val b = buckets[hv * levels + lv]
                if (b.size == 0) continue
                val q = (lv + 0.5f) / levels
                val zf = q * 3
                val ai = zf.toInt().coerceAtMost(2)
                var c = lerp(ramp[ai], ramp[ai + 1], zf - ai)
                val ht = hv / (heats - 1f)
                if (ht > 0) c = lerp(c, burnColor, ht * (0.35f + 0.65f * q))
                val paint = paints[hv * levels + lv]
                paint.color = c.copy(alpha = alpha * (0.55f + 0.45f * q)).toArgb()
                paint.strokeWidth = dotPx * 0.62f
                nc.drawPoints(b.data, 0, b.size, paint)
            }
        }
    }
}

/** A growable float buffer reused across frames, for drawPoints. */
private class FloatArrayBuilder {
    var data = FloatArray(512)
    var size = 0
    fun clear() { size = 0 }
    fun add(x: Float, y: Float) {
        if (size + 2 > data.size) data = data.copyOf(data.size * 2)
        data[size++] = x
        data[size++] = y
    }
}
