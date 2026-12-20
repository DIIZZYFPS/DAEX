@file:Suppress("MagicNumber") // it is drawing: the numbers are places in the picture

package com.daex.android.ui.components

import com.daex.android.framework.cards.ActionCard
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// The little pictures on the cards, in the dots of braille like Icarus himself: 10 x 4 characters
// of 2 x 4 dots. Pure functions of time, so they can be tested and drawn at any moment.

/** Dots with a level each: 0 is off, 3 the brightest, after the scheme's ramp. */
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

    fun frame(left: Int, top: Int, right: Int, bottom: Int, level: Int) {
        for (x in left + 1 until right) listOf(top, bottom).forEach { light(x, it, level) }
        for (y in top + 1 until bottom) listOf(left, right).forEach { light(it, y, level) }
    }

    /** A circle, or the part of it that `where` (dx, dy from the middle) keeps. */
    fun ring(cx: Float, cy: Float, r: Float, level: Int, where: (Float, Float) -> Boolean = { _, _ -> true }) =
        each { x, y ->
            val dx = x - cx
            val dy = y - cy
            if (abs(hypot(dx, dy) - r) < 0.5f && where(dx, dy)) light(x, y, level)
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
    CALL(2f), TEXT(1.8f), EMAIL(2.4f), PIN(2.4f), PLACES(2.6f), RIDE(1.6f), EVENT(2.6f), APP(2f), MEDIA(2.4f),
    SUN(3f), PARTLY(4f), CLOUD(4f), FOG(4f), RAIN(1.4f), SNOW(3.2f), STORM(2.8f);

    companion object {
        fun of(card: ActionCard): Figure = when (card.kind) {
            ActionCard.Kind.CALL -> CALL
            ActionCard.Kind.TEXT -> TEXT
            ActionCard.Kind.EMAIL -> EMAIL
            ActionCard.Kind.DIRECTIONS -> PIN
            ActionCard.Kind.PLACES -> PLACES
            ActionCard.Kind.RIDE -> RIDE
            ActionCard.Kind.EVENT -> EVENT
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
    /** Dithers in, moves for a few rounds, and rests. */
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
    const val WIDTH = 20
    const val HEIGHT = 16

    /** Pictures change this often, like a terminal's, not at every frame of the screen. */
    const val STEPS_PER_SECOND = 12
    private const val DITHER_S = 0.5f
    private const val MOVES_S = 5f
    private const val LAST = WIDTH + 3

    /** When the picture comes to rest. */
    fun seconds(figure: Figure, mood: Mood): Float = when (mood) {
        Mood.ARRIVES -> figure.seconds * (MOVES_S / figure.seconds).roundToInt()
        Mood.WORKS -> Float.POSITIVE_INFINITY
        Mood.ENDS, Mood.FAILS, Mood.FADES -> 0.8f
    }

    fun draw(figure: Figure, mood: Mood, at: Float): Dots {
        val end = seconds(figure, mood)
        val rests = at >= end
        val moves = mood == Mood.WORKS || mood == Mood.ARRIVES && !rests
        // A round ends in the pose it rests in.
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
            Figure.APP -> app(p)
            Figure.MEDIA -> media(p)
            Figure.SUN -> sun(9.5f, 7.5f, 3.2f, p)
            Figure.PARTLY -> {
                sun(13f, 5f, 2.6f, p)
                cloud(1 + sway(p), 6)
            }
            Figure.CLOUD -> cloud(3 + sway(p), 4)
            Figure.FOG -> fog(p)
            Figure.RAIN -> {
                cloud(3, 1)
                rain(p)
            }
            Figure.SNOW -> {
                cloud(3, 1)
                snow(p)
            }
            Figure.STORM -> {
                cloud(3, 1)
                rain(p * 2 % 1f, level = 1)
                bolt(p)
            }
        }
    }

    /** Rings twice: the receiver shivers and two waves go out. */
    private fun Dots.call(p: Float) {
        val rings = p < 0.5f
        val shiver = if (rings && (p * 24).toInt() % 2 == 1) 1 else 0
        stamp(RECEIVER, 2 + shiver, 4, 3)
        listOf(3.5f to 0.06f, 6.5f to 0.2f).forEach { (r, from) ->
            ring(9f, 7.5f, r, if (p in from..from + 0.35f) 3 else 1) { dx, dy -> dx > 0.4f && dy < -0.4f }
        }
    }

    /** Someone is typing. */
    private fun Dots.text(p: Float) {
        frame(1, 1, 18, 11, 2)
        stamp(listOf("##", "#."), 4, 12, 2)
        for (i in 0..2) {
            val up = p in i * 0.2f..i * 0.2f + 0.25f
            stamp(listOf("##", "##"), 4 + i * 5, if (up) 4 else 5, if (up) 3 else 2)
        }
    }

    /** A light runs down one fold of the flap and up the other. */
    private fun Dots.email(p: Float) {
        frame(1, 2, 18, 13, 2)
        for (x in 2..17) {
            val fold = 3 + (if (x < 10) x - 2 else 17 - x) * 5 / 7
            light(x, fold, if (abs(x - 2 - p * 24) < 2f) 3 else 2)
        }
    }

    /** Falls into place, and the ground answers. */
    private fun Dots.pin(p: Float) {
        val drop = if (p < 0.15f) ((0.15f - p) * 60).toInt() else 0
        stamp(PIN, 6, 1 - drop, 3)
        val wave = ((p - 0.15f) / 0.4f).takeIf { it in 0f..1f }
        for (x in 2..17) {
            val far = abs(x - 9.5f)
            if (wave != null && abs(far - 2 - wave * 6) < 1f) light(x, 14, 2) else if (far in 3f..5f) light(x, 14, 1)
        }
    }

    /** A sweep around you; what it passes lights up and fades. */
    private fun Dots.places(p: Float) {
        ring(9.5f, 7.5f, 7f, 1)
        stamp(listOf("##", "##"), 9, 7, 3)
        val sweep = p * TURN
        if (p < 1f) for (r in 2..6) light((9.5f + r * sin(sweep)).roundToInt(), (7.5f - r * cos(sweep)).roundToInt(), 1)
        listOf(0.12f to 5f, 0.38f to 4f, 0.7f to 5f).forEach { (turn, r) ->
            val x = (9.5f + r * sin(turn * TURN)).toInt()
            val y = (7.5f - r * cos(turn * TURN)).toInt()
            stamp(listOf("##", "##"), x, y, if ((p - turn + 1f) % 1f < 0.3f && p < 1f) 3 else 2)
        }
    }

    /** The car stays, the road moves. */
    private fun Dots.ride(p: Float) {
        stamp(CAR, 3, 4 + (if (p in 0.4f..0.5f) 1 else 0), 3)
        for (x in 0 until WIDTH) if ((x + (p * 12).toInt()) % 6 < 3) light(x, 13, 1)
    }

    /** Counts through the days and stops at one. */
    private fun Dots.event(p: Float) {
        frame(2, 2, 17, 15, 2)
        for (x in 3..16) light(x, 4, 2)
        listOf(5, 14).forEach { x -> for (y in 0..2) light(x, y, 2) }
        val at = (p * 24).toInt().coerceAtMost(MARKED)
        for (day in 0..11) {
            val x = 4 + day % 4 * 3
            val y = 6 + day / 4 * 3
            light(x, y, 1)
            if (day == at) stamp(listOf("##", "##"), x, y, 3)
        }
    }

    /** One of the squares opens. */
    private fun Dots.app(p: Float) {
        for (i in 0..8) {
            val x = 3 + i % 3 * 5
            val y = 1 + i / 3 * 5
            if (i != 4) stamp(SQUARE, x, y, 1)
        }
        val open = (sin(p * PI.toFloat()) * 5).roundToInt()
        for (y in 6 - open..9 + open) for (x in 8 - open..11 + open) put(x, y, 0)
        if (open == 0) stamp(SQUARE, 8, 6, 3) else frame(8 - open, 6 - open, 11 + open, 9 + open, 3)
    }

    private fun Dots.media(p: Float) {
        for (bar in 0..6) {
            val high = 6f + 3f * sin(p * TURN * (1 + bar % 3) + bar * 1.7f) + 2f * sin(p * TURN * 2 + bar)
            for (y in 0..high.roundToInt().coerceIn(1, 12)) {
                stamp(listOf("##"), bar * 3, 13 - y, if (y >= high.roundToInt() - 1) 3 else 2)
            }
        }
    }

    private fun Dots.sun(cx: Float, cy: Float, r: Float, p: Float) {
        each { x, y -> if (hypot(x - cx, y - cy) <= r) light(x, y, 3) }
        for (ray in 0..7) {
            val long = (ray + (p * 4).toInt()) % 2 == 0
            for (step in 2..(if (long) 4 else 2)) {
                val x = cx + (r + step) * cos(ray * TURN / 8)
                val y = cy + (r + step) * sin(ray * TURN / 8)
                light(x.roundToInt(), y.roundToInt(), if (long) 2 else 1)
            }
        }
    }

    /** Covers what is behind it. */
    private fun Dots.cloud(left: Int, top: Int) = CLOUD.forEachIndexed { y, row ->
        val from = row.indexOf('#')
        for (x in from..row.lastIndexOf('#')) {
            val edge = y == 0 || y == CLOUD.lastIndex || x < from + 1 || x > row.lastIndexOf('#') - 1 ||
                CLOUD[y - 1].getOrNull(x) != '#'
            put(left + x, top + y, if (edge) 3 else 1)
        }
    }

    private fun sway(p: Float) = (sin(p * TURN) * 1.4f).roundToInt()

    private fun Dots.rain(p: Float, level: Int = 2) {
        listOf(0, 4, 1, 5, 2).forEachIndexed { i, start ->
            val y = 10 + ((p * 6).toInt() + start) % 6
            light(5 + i * 3, y, level)
            if (y < 15) light(5 + i * 3, y + 1, level)
        }
    }

    private fun Dots.snow(p: Float) {
        listOf(0, 4, 2, 5, 1).forEachIndexed { i, start ->
            val y = ((p * 6).toInt() + start) % 6
            light(4 + i * 3 + (y / 2 + i) % 2, 10 + y, if (i % 2 == 0) 3 else 2)
        }
    }

    private fun Dots.bolt(p: Float) {
        val flash = p in 0.5f..0.56f || p in 0.64f..0.8f
        stamp(BOLT, 8, 9, if (flash) 3 else 2)
    }

    private fun Dots.fog(p: Float) {
        listOf(3, 6, 9, 12).forEachIndexed { i, y ->
            val shift = (sin(p * TURN + i * 1.6f) * 2).roundToInt()
            for (x in 3 + shift..16 + shift) if ((x - shift + i * 3) % 9 != 0) light(x, y, if (i % 2 == 0) 2 else 1)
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
        ".##........",
        "####.......",
        "####.......",
        ".###.......",
        ".###.......",
        "..###......",
        "...###.....",
        "....####.#.",
        ".....######",
        ".......####",
        "........##."
    )
    private val PIN = listOf(
        "..####..",
        ".######.",
        "###..###",
        "##....##",
        "###..###",
        ".######.",
        "..####..",
        "..####..",
        "...##...",
        "...##..."
    )
    private val CAR = listOf(
        "....######....",
        "...#..#...#...",
        "..##..#...##..",
        "##############",
        "##############",
        ".##.######.##.",
        ".##........##."
    )
    private val SQUARE = listOf("####", "####", "####", "####")
    private val CLOUD = listOf(
        ".....####.....",
        "...########...",
        ".###########..",
        "#############.",
        "##############",
        "##############",
        ".############."
    )
    private val BOLT = listOf("..##", ".##.", "####", "..#.", ".#..", "#...")
}
