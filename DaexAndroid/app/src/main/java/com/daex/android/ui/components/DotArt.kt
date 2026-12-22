@file:Suppress("MagicNumber") // it is drawing: the numbers are places in the picture

package com.daex.android.ui.components

import com.daex.android.framework.cards.ActionCard
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// The little pictures on the cards, in a fine stippled dot matrix like Icarus himself:
// 36 x 28 dots (18 x 7 braille cells) with 3 tonal levels (shadow/glass, form, bright highlight).
// Pure functions of time, so they can be tested and drawn at any moment.

/** Dots with a level each: 0 is off, 3 the brightest, after the scheme's ramp. */
@Suppress("TooManyFunctions") // drawing primitives
class Dots(val width: Int, val height: Int) {
    private val levels = IntArray(width * height)

    operator fun get(x: Int, y: Int): Int = if (x in 0 until width && y in 0 until height) levels[y * width + x] else 0

    /** The brighter one wins; what falls outside is left out. */
    fun light(x: Int, y: Int, level: Int) {
        if (x in 0 until width && y in 0 until height) levels[y * width + x] = maxOf(this[x, y], level)
    }

    fun put(x: Int, y: Int, level: Int) {
        if (x in 0 until width && y in 0 until height) levels[y * width + x] = level
    }

    fun stamp(art: List<String>, left: Int, top: Int, level: Int) = art.forEachIndexed { y, row ->
        row.forEachIndexed { x, c -> if (c == '#') light(left + x, top + y, level) }
    }

    /** Multi-tone stamp: '1'..'3' write that level (overwriting dimmer dots), '0' clears, '.' skips. */
    fun stampLevels(art: List<String>, left: Int, top: Int) = art.forEachIndexed { y, row ->
        row.forEachIndexed { x, c ->
            when (c) {
                '0' -> put(left + x, top + y, 0)
                '1' -> light(left + x, top + y, 1)
                '2' -> light(left + x, top + y, 2)
                '3' -> light(left + x, top + y, 3)
            }
        }
    }

    fun fillRect(left: Int, top: Int, right: Int, bottom: Int, level: Int) {
        for (y in top..bottom) for (x in left..right) light(x, y, level)
    }

    fun clearRect(left: Int, top: Int, right: Int, bottom: Int) {
        for (y in top..bottom) for (x in left..right) put(x, y, 0)
    }

    /** Rounded-corner rectangle outline (corners pulled in by 1 dot). */
    fun frame(left: Int, top: Int, right: Int, bottom: Int, level: Int) {
        for (x in left + 1 until right) listOf(top, bottom).forEach { light(x, it, level) }
        for (y in top + 1 until bottom) listOf(left, right).forEach { light(it, y, level) }
    }

    /** A circle, or the part of it that `where` (dx, dy from the middle) keeps. */
    fun ring(cx: Float, cy: Float, r: Float, level: Int, where: (Float, Float) -> Boolean = { _, _ -> true }) =
        each { x, y ->
            val dx = x - cx
            val dy = y - cy
            if (abs(hypot(dx, dy) - r) < 0.55f && where(dx, dy)) light(x, y, level)
        }

    fun disc(cx: Float, cy: Float, r: Float, level: Int, overwrite: Boolean = false) = each { x, y ->
        if (hypot(x - cx, y - cy) <= r) {
            if (overwrite) put(x, y, level) else light(x, y, level)
        }
    }

    fun ellipseRing(cx: Float, cy: Float, rx: Float, ry: Float, level: Int) = each { x, y ->
        val nx = (x - cx) / rx
        val ny = (y - cy) / ry
        val d = hypot(nx, ny)
        if (abs(d - 1f) < 0.16f) light(x, y, level)
    }

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, level: Int) {
        val steps = maxOf(abs(x1 - x0), abs(y1 - y0)).roundToInt().coerceAtLeast(1)
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            light((x0 + (x1 - x0) * t).roundToInt(), (y0 + (y1 - y0) * t).roundToInt(), level)
        }
    }

    fun each(dot: (x: Int, y: Int) -> Unit) {
        for (y in 0 until height) for (x in 0 until width) dot(x, y)
    }

    val lit: Int get() = levels.count { it > 0 }

    /** As braille characters, for tests and logs. */
    override fun toString() = (0 until height step 4).joinToString("\n") { top ->
        (0 until width step 2).joinToString("") { left ->
            val bits = BRAILLE.withIndex().sumOf { (bit, at) ->
                if (this[left + at.first, top + at.second] > 0) 1 shl bit else 0
            }
            (0x2800 + bits).toChar().toString()
        }
    }

    private companion object {
        val BRAILLE = listOf(0 to 0, 0 to 1, 0 to 2, 1 to 0, 1 to 1, 1 to 2, 0 to 3, 1 to 3)
    }
}

/** What there is a picture of, and how long one round of its movement takes. */
enum class Figure(val seconds: Float) {
    CALL(2f), TEXT(1.8f), EMAIL(2.4f), PIN(2.4f), PLACES(2.8f), RIDE(1.6f), EVENT(2.6f), TIMER(3.8f),
    APP(2.2f), MEDIA(2.4f), SUN(3.2f), PARTLY(4f), CLOUD(4f), FOG(4.2f), RAIN(1.4f), SNOW(3.2f), STORM(2.8f);

    companion object {
        fun of(card: ActionCard): Figure = when (card.kind) {
            ActionCard.Kind.CALL -> CALL
            ActionCard.Kind.TEXT -> TEXT
            ActionCard.Kind.EMAIL -> EMAIL
            ActionCard.Kind.DIRECTIONS -> PIN
            ActionCard.Kind.PLACES -> PLACES
            ActionCard.Kind.RIDE -> RIDE
            ActionCard.Kind.EVENT -> EVENT
            ActionCard.Kind.TIMER -> TIMER
            ActionCard.Kind.APP -> APP
            ActionCard.Kind.MEDIA -> MEDIA
            ActionCard.Kind.WEATHER -> sky(card.forecast?.headline.orEmpty())
        }

        /** The words of `Weather.sky`. */
        fun sky(words: String): Figure = when {
            "thunder" in words -> STORM
            "snow" in words -> SNOW
            "rain" in words || "drizzle" in words -> RAIN
            "fog" in words -> FOG
            "partly" in words -> PARTLY
            words == "clear" -> SUN
            else -> CLOUD
        }
    }
}

/** How a picture behaves: what its card is doing. */
enum class Mood {
    /** Dithers in, and keeps moving while the card is open. */
    ARRIVES,

    /** Keeps moving while something is under way. */
    WORKS,

    /** One bright line passes over it, and it dims. */
    ENDS,

    /** Parts of it are missing. */
    FAILS,

    /** It crumbles: put aside, or too old. */
    FADES;

    companion object {
        fun of(state: ActionCard.State): Mood = when (state) {
            ActionCard.State.WAITING, ActionCard.State.SHOWN -> ARRIVES
            ActionCard.State.WORKING -> WORKS
            ActionCard.State.DONE -> ENDS
            ActionCard.State.FAILED -> FAILS
            ActionCard.State.DISMISSED, ActionCard.State.EXPIRED -> FADES
        }
    }
}

@Suppress("TooManyFunctions") // one per picture
object DotArt {
    const val WIDTH = 36
    const val HEIGHT = 28

    /** Crisp stepped cadence: smooth motion while preserving the terminal dot-matrix feel. */
    const val STEPS_PER_SECOND = 16
    const val DITHER_S = 0.5f
    private const val LAST = WIDTH + 4

    /** The moment for a picture that shouldn't move. */
    const val STILL = Float.POSITIVE_INFINITY

    /** When the picture comes to rest, if it does. */
    fun seconds(mood: Mood): Float = when (mood) {
        Mood.ARRIVES, Mood.WORKS -> STILL
        Mood.ENDS, Mood.FAILS, Mood.FADES -> 0.8f
    }

    fun draw(figure: Figure, mood: Mood, at: Float): Dots {
        val end = seconds(mood)
        val rests = at >= end
        val moves = !rests && (mood == Mood.WORKS || mood == Mood.ARRIVES)
        // A round ends in the pose of a still picture.
        val dots = picture(figure, if (moves) at / figure.seconds % 1f else 1f)
        when (mood) {
            Mood.ARRIVES -> dots.keep(at / DITHER_S)
            Mood.WORKS -> Unit
            Mood.ENDS -> {
                val line = if (rests) LAST else (at / end * LAST).toInt()
                dots.each { x, y ->
                    if (x < line) dots.put(x, y, dots[x, y].coerceAtMost(2))
                    if (x == line && dots[x, y] > 0) dots.put(x, y, 3)
                }
            }
            Mood.FAILS -> dots.keep(1f - 0.3f * (at / end).coerceAtMost(1f))
            Mood.FADES -> {
                dots.keep(1f - 0.55f * (at / end).coerceAtMost(1f))
                dots.each { x, y -> dots.put(x, y, dots[x, y].coerceAtMost(1)) }
            }
        }
        return dots
    }

    /** Leaves `share` of the dots, spread evenly. */
    private fun Dots.keep(share: Float) {
        if (share < 1f) each { x, y -> if ((BAYER[y % 4][x % 4] + 0.5f) / 16f > share) put(x, y, 0) }
    }

    /** `p` runs from 0 to 1 in one round. */
    @Suppress("CyclomaticComplexMethod") // one line per picture
    private fun picture(figure: Figure, p: Float) = Dots(WIDTH, HEIGHT).apply {
        when (figure) {
            Figure.CALL -> call(p)
            Figure.TEXT -> text(p)
            Figure.EMAIL -> email(p)
            Figure.PIN -> pin(p)
            Figure.PLACES -> places(p)
            Figure.RIDE -> ride(p)
            Figure.EVENT -> event(p)
            Figure.TIMER -> timer(p)
            Figure.APP -> app(p)
            Figure.MEDIA -> media(p)
            Figure.SUN -> sun(17.5f, 13.5f, 5.2f, p)
            Figure.PARTLY -> {
                sun(23.5f, 8.5f, 4.2f, p)
                cloud(2 + sway(p), 10)
            }
            Figure.CLOUD -> cloud(6 + sway(p), 8)
            Figure.FOG -> fog(p)
            Figure.RAIN -> {
                cloud(6, 2)
                rain(p)
            }
            Figure.SNOW -> {
                cloud(6, 2)
                snow(p)
            }
            Figure.STORM -> {
                val flash = p in 0.50f..0.57f || p in 0.65f..0.78f
                cloud(6, 2, undersideFlash = flash)
                rain(p * 2 % 1f, level = 1)
                bolt(flash)
            }
        }
    }

    /** Rings twice: the sculpted receiver trembles and three signal arcs ripple outward. */
    private fun Dots.call(p: Float) {
        val rings = p < 0.55f
        val shiver = if (rings && (p * 28).toInt() % 2 == 1) 1 else 0
        stampLevels(RECEIVER, 4 + shiver, 6)
        listOf(5.5f to 0.05f, 9.2f to 0.16f, 12.8f to 0.28f).forEach { (r, from) ->
            val age = p - from
            val level = when {
                age in 0f..0.22f -> 3
                age in 0.22f..0.42f -> 2
                else -> 1
            }
            ring(16.5f, 13.5f, r, level) { dx, dy -> dx > 1.2f && dy < -1.2f }
        }
    }

    /** Rounded speech bubble with a smooth wave of three typing dots. */
    private fun Dots.text(p: Float) {
        frame(4, 4, 31, 19, 2)
        for (x in 6..29) light(x, 4, 3)
        // Smooth tapered tail at bottom-left.
        stampLevels(listOf("2000", "221.", "21..", "2..."), 8, 19)
        for (i in 0..2) {
            val phase = (p - i * 0.16f + 1f) % 1f
            val lift = if (phase < 0.45f) sin(phase / 0.45f * PI.toFloat()) else 0f
            val cy = 12.2f - lift * 2.4f
            val level = if (lift > 0.35f) 3 else 2
            disc(11.5f + i * 6f, cy, 1.45f, level, overwrite = true)
        }
    }

    /** Rounded envelope with a luminous specular pulse tracing the fold. */
    private fun Dots.email(p: Float) {
        frame(4, 6, 31, 22, 2)
        for (x in 6..29) light(x, 6, 3)
        // Subtle lower-fold creases.
        line(6f, 20f, 14f, 14f, 1)
        line(29f, 20f, 21f, 14f, 1)
        // V-flap with moving light pulse.
        val cursor = 5f + p * 34f
        for (x in 5..30) {
            val foldY = 7f + (if (x <= 17) x - 5 else 30 - x) * 7.5f / 12f
            val y = foldY.roundToInt()
            val near = abs(x - cursor)
            val level = if (near < 2.2f) 3 else 2
            light(x, y, level)
            if (near < 2.2f) light(x, y + 1, 2)
        }
        // Center seal glint as the pulse passes the vertex.
        if (abs(cursor - 17.5f) < 3.5f) {
            disc(17.5f, 15f, 1.4f, 3)
        }
    }

    /** Sculpted map pin drops cleanly into place and sends oval ripples across the ground. */
    private fun Dots.pin(p: Float) {
        val drop = when {
            p < 0.16f -> {
                val u = 1f - p / 0.16f
                (u * u * 10f).roundToInt()
            }
            p < 0.24f -> {
                val u = (p - 0.16f) / 0.08f
                -(sin(u * PI.toFloat()) * 1.4f).roundToInt()
            }
            else -> 0
        }
        stampLevels(PIN, 11, 3 - drop)
        // Resting shadow ellipse under the tip.
        ellipseRing(17.5f, 22.5f, 4.5f, 1.6f, 1)
        listOf(0.16f, 0.34f).forEach { start ->
            val wave = (p - start) / 0.45f
            if (wave in 0f..1f) {
                val level = if (wave < 0.45f) 3 else 2
                ellipseRing(17.5f, 22.5f, 3.5f + wave * 11f, 1.2f + wave * 3.2f, level)
            }
        }
    }

    /** Radar sweep with fading phosphor wedge lighting up nearby places. */
    private fun Dots.places(p: Float) {
        val cx = 17.5f
        val cy = 13.5f
        ring(cx, cy, 11.8f, 2)
        ring(cx, cy, 6.2f, 1)
        // Cardinal ticks.
        listOf(17 to 1, 18 to 1, 17 to 26, 18 to 26, 5 to 13, 5 to 14, 30 to 13, 30 to 14)
            .forEach { (x, y) -> light(x, y, 2) }
        disc(cx, cy, 1.3f, 3)
        val sweep = p * TURN
        if (p < 1f) {
            // Phosphor wedge trailing behind the rotating sweep arm.
            each { x, y ->
                val dx = x - cx
                val dy = y - cy
                val r = hypot(dx, dy)
                if (r in 2.2f..11.2f) {
                    val ang = (atan2(dx, -dy) + TURN) % TURN
                    val behind = (sweep - ang + TURN) % TURN
                    when {
                        behind < 0.14f -> light(x, y, 2)
                        behind < 0.75f -> light(x, y, 1)
                    }
                }
            }
        }
        listOf(0.11f to 8.5f, 0.36f to 6.8f, 0.64f to 9.2f, 0.84f to 5.5f).forEach { (turn, r) ->
            val bx = cx + r * sin(turn * TURN)
            val by = cy - r * cos(turn * TURN)
            val age = (p - turn + 1f) % 1f
            val hot = age < 0.28f && p < 1f
            disc(bx, by, 1.15f, if (hot) 3 else 2)
            if (age in 0.02f..0.22f && p < 1f) ring(bx, by, 2.2f + age * 8f, 1)
        }
    }

    /**
     * Sleek fastback sedan cruising right: sculpted body & tinted glass with passing reflection,
     * carved wheel arches, spinning spoked wheels, glowing headlight beam, and two-layer parallax road.
     */
    private fun Dots.ride(p: Float) {
        val bob = if (p in 0.42f..0.52f || p in 0.86f..0.92f) 1 else 0
        val left = 3
        val top = 9 + bob
        slipstream(p)
        headlightBeam(14 + bob, p)
        stampLevels(CAR, left, top)
        cabinGlint(left, top, p)
        val wheelAngle = p * TURN * 2f
        wheel(left + 7f, top + 9f, wheelAngle)
        wheel(left + 21f, top + 9f, wheelAngle)
        for (x in 1 until WIDTH - 1) light(x, 22, 1)
        val dashShift = (p * 20).toInt()
        for (x in 0 until WIDTH) if ((x + dashShift) % 10 < 5) light(x, 24, 2)
    }

    private fun Dots.slipstream(p: Float) {
        val shift = (p * 16).toInt()
        for (i in 0..2) {
            val sx = ((3 - i * 2 - shift) % 6 + 6) % 6
            if (sx <= 3) light(sx, 11 + i * 2, 1)
        }
    }

    private fun Dots.headlightBeam(beamY: Int, p: Float) {
        val phase = (p * 16).toInt()
        for (dx in 0..4) {
            val spread = dx / 2
            for (dy in -spread..spread + 1) {
                val isCore = dx <= 1 && dy in 0..1
                if (isCore || (dx + phase) % 3 != 0) light(31 + dx, beamY + dy, if (isCore) 2 else 1)
            }
        }
    }

    private fun Dots.cabinGlint(left: Int, top: Int, p: Float) {
        val glintX = left + 7 + (14 - (p * 20).toInt() % 18)
        if (glintX in (left + 6)..(left + 19)) {
            if (this[glintX, top + 1] == 1) put(glintX, top + 1, 2)
            if (this[glintX - 1, top + 2] == 1) put(glintX - 1, top + 2, 2)
        }
    }

    private fun Dots.wheel(wx: Float, wy: Float, angle: Float) {
        disc(wx, wy, 2.4f, 0, overwrite = true)
        ring(wx, wy, 2.0f, 2)
        light(wx.roundToInt(), wy.roundToInt(), 3)
        for (s in 0..1) {
            val a = angle + s * PI.toFloat()
            light((wx + cos(a) * 1.35f).roundToInt(), (wy + sin(a) * 1.35f).roundToInt(), 3)
        }
    }

    /** Rounded calendar with top rings, header bar, and a highlighted day stepping into place. */
    private fun Dots.event(p: Float) {
        fillRect(6, 5, 29, 8, 2)
        frame(5, 4, 30, 24, 2)
        for (x in 6..29) light(x, 4, 3)
        // Twin binding rings at the top.
        listOf(11, 24).forEach { x ->
            for (y in 2..5) {
                light(x, y, 3)
                light(x + 1, y, 2)
            }
        }
        val at = (p * 22).toInt().coerceAtMost(MARKED)
        for (day in 0..11) {
            val x = 8 + day % 4 * 6
            val y = 11 + day / 4 * 4
            fillRect(x, y, x + 1, y + 1, 1)
            if (day == at) {
                val pulse = if (p < 0.7f || (p * 16).toInt() % 2 == 0) 3 else 2
                fillRect(x, y, x + 2, y + 1, pulse)
            }
        }
    }

    /** Precision hourglass: drains steadily, pauses when full, then does a subtle 180° flip. */
    private fun Dots.timer(p: Float) {
        if (p >= 1f) {
            drawHourglass(drain = 0.5f, streamPhase = 0f, flowing = true)
            return
        }
        when {
            p < 0.78f -> drawHourglass(drain = 0.08f + 0.84f * (p / 0.78f), streamPhase = p, flowing = true)
            p < 0.85f -> drawHourglass(drain = 0.92f, streamPhase = 0f, flowing = false)
            else -> {
                val u = ((p - 0.85f) / 0.14f).coerceIn(0f, 1f)
                val eased = u * u * (3f - 2f * u)
                val angle = eased * PI.toFloat()
                val snapshot = Dots(WIDTH, HEIGHT).apply {
                    drawHourglass(drain = 0.92f, streamPhase = 0f, flowing = false)
                }
                rotateFrom(snapshot, angle)
            }
        }
    }

    private fun Dots.drawHourglass(drain: Float, streamPhase: Float, flowing: Boolean) {
        val cx = 17.5f
        for (x in 9..26) {
            light(x, 3, 3)
            light(x, 4, 2)
            light(x, 23, 2)
            light(x, 24, 3)
        }
        val upperSandTop = (5.5f + drain * 6.5f).roundToInt()
        val lowerSandHeight = 1.0f + drain * 6.0f
        for (y in 5..22) {
            val halfW = 1.0f + 6.4f * (abs(y - 13.5f) / 8.5f).pow(0.75f)
            val leftX = (cx - halfW).roundToInt()
            val rightX = (cx + halfW).roundToInt()
            light(leftX, y, 3)
            light(rightX, y, 2)
            if (y in upperSandTop..12) fillUpperSand(y, leftX, rightX, y == upperSandTop)
            if (y in 16..22) fillLowerSand(y, leftX, rightX, cx, lowerSandHeight)
        }
        if (flowing) fallingGrains(streamPhase, (22 - lowerSandHeight).roundToInt().coerceIn(15, 22))
    }

    private fun Dots.rotateFrom(source: Dots, angle: Float) {
        val cx = 17.5f
        val cy = 13.5f
        val c = cos(angle)
        val s = sin(angle)
        source.each { x, y ->
            val level = source[x, y]
            if (level > 0) {
                val dx = x - cx
                val dy = y - cy
                val rx = (cx + dx * c - dy * s).roundToInt()
                val ry = (cy + dx * s + dy * c).roundToInt()
                light(rx, ry, level)
            }
        }
    }

    private fun Dots.fillUpperSand(y: Int, leftX: Int, rightX: Int, isTopRim: Boolean) {
        for (x in leftX + 1 until rightX) {
            val level = if (isTopRim) 3 else if ((x + y) % 2 == 0) 2 else 1
            light(x, y, level)
        }
    }

    private fun Dots.fillLowerSand(y: Int, leftX: Int, rightX: Int, cx: Float, height: Float) {
        val fromBottom = 22 - y
        val coneRadius = (height - fromBottom) * 1.15f
        if (coneRadius < 0f) return
        for (x in leftX + 1 until rightX) {
            val dist = abs(x - cx)
            if (dist > coneRadius) continue
            val isCrest = dist < 1.2f && fromBottom >= height.toInt() - 1
            val level = when {
                isCrest -> 3
                dist > coneRadius - 1.2f -> 2
                (x + y) % 2 == 0 -> 2
                else -> 1
            }
            light(x, y, level)
        }
    }

    private fun Dots.fallingGrains(p: Float, floorY: Int) {
        val grainOffset = (p * 20).toInt()
        for (y in 13..floorY) {
            val lit = ((y - grainOffset) % 3 + 3) % 3 == 0
            light(17, y, if (lit) 3 else 1)
            if (lit && y >= 14) light(18, y, 2)
        }
    }

    /** 3x3 launcher grid of rounded tiles; the center app blooms cleanly open. */
    private fun Dots.app(p: Float) {
        for (i in 0..8) {
            if (i == 4) continue
            val x = 5 + i % 3 * 10
            val y = 3 + i / 3 * 8
            fillRect(x + 1, y + 1, x + 4, y + 4, 1)
            frame(x, y, x + 5, y + 5, 2)
        }
        val bloom = sin(p * PI.toFloat()).coerceAtLeast(0f)
        val open = (bloom * 7f).roundToInt()
        val l = 15 - open
        val t = 11 - (open * 0.8f).roundToInt()
        val r = 20 + open
        val b = 16 + (open * 0.8f).roundToInt()
        clearRect(l - 1, t - 1, r + 1, b + 1)
        if (open == 0) {
            fillRect(16, 12, 19, 15, 2)
            frame(15, 11, 20, 16, 3)
        } else {
            fillRect(l + 1, t + 1, r - 1, b - 1, 1)
            frame(l, t, r, b, 3)
            if (open >= 3) frame(l + 2, t + 2, r - 2, b - 2, 2)
        }
    }

    /** 8-band audio spectrum with shaded bars and floating peak-hold dots. */
    private fun Dots.media(p: Float) {
        for (bar in 0..7) {
            val h = 10f + 5.5f * sin(p * TURN * (1 + bar % 3) + bar * 1.4f) + 3.2f * sin(p * TURN * 2 + bar * 0.9f)
            val height = h.roundToInt().coerceIn(3, 19)
            val peak = (height + 2 + (sin(p * TURN + bar) * 1.2f).roundToInt()).coerceAtMost(22)
            val x = 2 + bar * 4
            for (dy in 0 until height) {
                val y = 23 - dy
                val level = when {
                    dy >= height - 2 -> 3
                    dy >= height / 2 -> 2
                    else -> 1
                }
                light(x, y, level)
                light(x + 1, y, level)
                light(x + 2, y, if (level > 1) level - 1 else 1)
            }
            // Floating peak-hold cap.
            val py = 23 - peak
            light(x, py, 3)
            light(x + 1, py, 3)
            light(x + 2, py, 2)
        }
    }

    private fun Dots.sun(cx: Float, cy: Float, r: Float, p: Float) {
        disc(cx, cy, r, 2)
        disc(cx, cy, r - 1.3f, 3)
        val rot = p * TURN / 8f
        for (ray in 0..7) {
            val angle = ray * TURN / 8f + rot
            val long = (ray + (p * 4).toInt()) % 2 == 0
            val reach = if (long) 5 else 3
            for (step in 2..reach) {
                val x = (cx + (r + step) * cos(angle)).roundToInt()
                val y = (cy + (r + step) * sin(angle)).roundToInt()
                val level = when {
                    step == 2 && long -> 3
                    step <= reach - 1 -> 2
                    else -> 1
                }
                light(x, y, level)
            }
        }
    }

    /** Volumetric multi-lobe cumulus cloud; covers what sits behind it. */
    private fun Dots.cloud(left: Int, top: Int, undersideFlash: Boolean = false) {
        CLOUD.forEachIndexed { y, row ->
            val from = row.indexOf('#')
            if (from < 0) return@forEachIndexed
            val to = row.lastIndexOf('#')
            for (x in from..to) {
                if (row[x] == '#') put(left + x, top + y, cloudLevel(x, y, from, to, undersideFlash))
            }
        }
    }

    private fun cloudLevel(x: Int, y: Int, from: Int, to: Int, undersideFlash: Boolean): Int {
        val topEdge = y == 0 || CLOUD[y - 1].getOrNull(x) != '#'
        val bottomEdge = y == CLOUD.lastIndex || CLOUD[y + 1].getOrNull(x) != '#'
        val sideEdge = x == from || x == to
        return when {
            bottomEdge && undersideFlash -> 3
            topEdge || (sideEdge && y < CLOUD.size / 2) -> 3
            bottomEdge -> 1
            y < CLOUD.size - 3 -> 2
            else -> 1
        }
    }

    private fun sway(p: Float) = (sin(p * TURN) * 2.2f).roundToInt()

    private fun Dots.rain(p: Float, level: Int = 2) {
        listOf(0, 5, 2, 7, 3, 6).forEachIndexed { i, start ->
            val step = ((p * 10).toInt() + start) % 10
            val y = 15 + step
            val x = 8 + i * 4 - step / 3
            if (y <= 25) light(x, y, if (level >= 2) 3 else 1)
            if (y - 1 in 15..25) light(x + 1, y - 1, level)
            if (y - 2 in 15..25) light(x + 1, y - 2, 1)
            // Subtle splash dot at the ground.
            if (step == 9 && level >= 2) {
                light(x - 1, 25, 1)
                light(x + 1, 25, 1)
            }
        }
    }

    private fun Dots.snow(p: Float) {
        listOf(0, 6, 2, 8, 4, 9, 1).forEachIndexed { i, start ->
            val step = ((p * 11).toInt() + start) % 11
            val y = 15 + step
            val drift = (sin(step * 0.7f + i * 1.3f) * 1.4f).roundToInt()
            val x = 7 + i * 4 + drift
            light(x, y, if (i % 2 == 0) 3 else 2)
            if (i % 3 == 0 && y < 25) light(x + 1, y, 1)
        }
    }

    private fun Dots.bolt(flash: Boolean) {
        val level = if (flash) 3 else 2
        stamp(BOLT, 14, 14, level)
        if (flash) {
            light(15, 19, 3)
            light(19, 17, 2)
        }
    }

    private fun Dots.fog(p: Float) {
        listOf(5, 9, 13, 17, 21).forEachIndexed { i, y ->
            val shift = (sin(p * TURN + i * 1.3f) * 3.2f).roundToInt()
            val start = 5 + shift
            val end = 30 + shift
            for (x in start..end) {
                if ((x - shift + i * 4) % 13 == 0) continue
                val edge = minOf(x - start, end - x)
                val level = when {
                    edge < 3 -> 1
                    i % 2 == 0 -> 2
                    else -> 1
                }
                light(x, y, level)
                if (i % 2 == 0 && edge > 5) light(x, y + 1, 1)
            }
        }
    }

    private const val TURN = (2 * PI).toFloat()
    private const val MARKED = 9

    private val BAYER = listOf(
        intArrayOf(0, 8, 2, 10),
        intArrayOf(12, 4, 14, 6),
        intArrayOf(3, 11, 1, 9),
        intArrayOf(15, 7, 13, 5)
    )

    private val RECEIVER = listOf(
        "...333............",
        "..32223...........",
        ".3222223..........",
        ".3222223..........",
        "..32223...........",
        "..3223............",
        "...3223...........",
        "....3223..........",
        ".....3223.........",
        "......3223........",
        ".......3223.......",
        "........322333....",
        ".........322223...",
        "..........322223..",
        "...........322223.",
        "............32223.",
        ".............333.."
    )

    private val PIN = listOf(
        "....333333....",
        "..3322222233..",
        ".322233332223.",
        ".322300003223.",
        "32230000003223",
        "32230000003223",
        "32230000003223",
        ".322300003223.",
        ".322233332223.",
        "..3222222223..",
        "...32222223...",
        "....322223....",
        ".....3223.....",
        "......33......",
        "......33......",
        ".......2......"
    )

    // 28 x 9 sculpted fastback sedan body (wheels are drawn dynamically inside the carved arches).
    private val CAR = listOf(
        "........33333333............",
        "......321111211123..........",
        ".....32111112111123.........",
        "....321111112111112333......",
        "..33333333333333333333333...",
        ".32222222222222222222222233.",
        ".322222222222222222222222233",
        ".222200000222222222000002222",
        "..1100000001111111000000011."
    )

    private val CLOUD = listOf(
        "........######..........",
        "......##########........",
        ".....############.......",
        "....###############.....",
        "..###################...",
        ".#####################..",
        "#######################.",
        "########################",
        "########################",
        ".######################.",
        "..####################.."
    )

    private val BOLT = listOf(
        "....###.",
        "...###..",
        "..###...",
        ".######.",
        "....###.",
        "...##...",
        "..##....",
        ".##.....",
        "##......",
        "#......."
    )
}
