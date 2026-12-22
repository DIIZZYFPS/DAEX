package com.daex.android.framework.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.provider.AlarmClock
import android.util.Log
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.ActionCard.Kind
import com.daex.android.framework.cards.CardActions
import com.daex.android.framework.cards.Lengths
import com.daex.android.framework.cards.Route
import com.daex.android.framework.cards.Spot
import java.io.IOException
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

/**
 * What the action tools do: a card for the user to confirm ([CardActions] does what it says).
 * Timers and alarms need none, being harmless and easy to undo.
 */
@Suppress("TooManyFunctions") // one per tool
class PhoneActions(
    private val context: Context,
    private val contacts: Contacts,
    private val whereabouts: Whereabouts,
    private val maps: Maps
) {

    /**
     * The distance and time to a place, in the chat. Without a position or a connection, the card
     * offers the maps app instead.
     */
    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    suspend fun navigate(destination: String, from: String, mode: String): ToolResult {
        val travel = when (mode.lowercase()) {
            "walking", "walk", "on foot" -> "walking"
            "transit", "bus", "train", "subway", "metro", "public transport" -> "transit"
            "bicycling", "cycling", "bike" -> "bicycling"
            else -> "driving"
        }
        val choice = TRAVEL.indexOfFirst { it.value == travel }
        val start = if (destination.lowercase() in OWN_PLACES) null else online { start(from) }
        // The maps app may know where the user is, or lives.
        if (start == null) return card(Kind.DIRECTIONS, destination, choices = TRAVEL, choice = choice)
        val place = online { maps.find(destination, start) } ?: return ToolResult(
            "error: no place called $destination was found. If it isn't a place on Earth, answer from what you know. " +
                "Otherwise say you couldn't find it, and ask which city it is in."
        )
        if (travel == "transit" && start.distanceTo(place.spot) > TRANSIT_M) {
            return ToolResult("error: that is too far for buses and trains. Answer from what you know, without a tool.")
        }
        val route = maps.withTrip(Route(start, place.spot), travel)
        val text = describe(route, travel, place.address)
        val card = shown(Kind.DIRECTIONS, place.spot.name, text)
            .copy(detail = place.address, choices = TRAVEL, choice = choice, route = route)
        // Without a time there is nothing for the model to add: it would only ask where the user is.
        return if (travel in route.trips) ToolResult.show(card, text) else ToolResult(text, reply = text, card = card)
    }

    private suspend fun start(from: String): Spot? =
        if (Whereabouts.isHere(from)) {
            whereabouts.here(precise = true)
        } else {
            maps.find(from, whereabouts.here(precise = false))?.spot
        }

    @Suppress("ReturnCount")
    suspend fun findPlaces(query: String): ToolResult {
        val places = online { whereabouts.here(precise = true)?.let { maps.near(query, it) } }
            ?: return card(Kind.PLACES, query)
        if (places.isEmpty()) {
            return ToolResult(
                "Nothing found nearby for $query. If the user is looking for a place, tell them so. " +
                    "Otherwise answer their question from what you know."
            )
        }
        val list = places.joinToString("; ") { place ->
            listOf(place.spot.name, place.address, Lengths.distance(place.meters))
                .filter { it.isNotEmpty() }.joinToString(", ")
        }
        val text = "Closest for $query, distances in a straight line: $list."
        val title = Nearby.plain(query).replaceFirstChar { it.uppercase() }
        val card = shown(Kind.PLACES, title, text).copy(choice = ActionCard.NO_CHOICE, places = places)
        return ToolResult.show(card, text)
    }

    /** Null without a connection, where the card for the maps app is still of use. */
    private suspend fun <T> online(ask: suspend () -> T?): T? = try {
        ask()
    } catch (e: IOException) {
        Log.w("PhoneActions", "map services unavailable", e)
        null
    }

    private fun shown(kind: Kind, title: String, text: String) =
        ActionCard(UUID.randomUUID().toString(), kind, title, state = ActionCard.State.SHOWN, outcome = text)

    suspend fun phoneCall(who: String): ToolResult = toPerson(Kind.CALL, who, contacts.phone(who))

    suspend fun sendMessage(who: String, text: String): ToolResult =
        toPerson(Kind.TEXT, who, contacts.phone(who), text = text)

    suspend fun sendEmail(to: String, subject: String, body: String): ToolResult =
        toPerson(Kind.EMAIL, to, contacts.email(to), detail = subject, text = body)

    fun setAlarm(time: String, label: String, tonight: Boolean): ToolResult {
        val given = ToolTimes.time(time) ?: return ToolResult("error: time must be 24-hour HH:MM, like 06:30.")
        val at = if (tonight) ToolTimes.evening(given) else given
        fun alarmIntent(skipUi: Boolean) = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            .apply { if (label.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, label) }
        return startWithFallback(
            alarmIntent(skipUi = true),
            alarmIntent(skipUi = false),
            "Alarm for ${ToolTimes.say(at)} sent to your clock app."
        )
    }

    fun setTimer(length: String, label: String = "", fallbackQuestion: String = ""): ToolResult {
        val seconds = ToolTimes.length(length) ?: ToolTimes.length(fallbackQuestion) ?: 0
        if (seconds !in 1..MAX_TIMER_SECONDS) {
            return ToolResult.ask(
                "How long should the timer be? Give me a length like 5 minutes or 90 seconds, up to 24 hours."
            )
        }
        val shownLength = ToolTimes.sayLength(seconds)
        return card(
            kind = Kind.TIMER,
            title = shownLength,
            detail = label.trim(),
            value = seconds.toString()
        )
    }

    fun createEvent(title: String, start: String): ToolResult {
        val at = ToolTimes.dateTime(start) ?: return ToolResult("error: start must look like 2026-01-31T14:00.")
        val begin = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return card(Kind.EVENT, title, detail = ToolTimes.say(at), value = begin.toString())
    }

    fun requestRide(destination: String, service: String): ToolResult {
        val installed = RIDES.filter { context.packageManager.getLaunchIntentForPackage(it.value) != null }
        val wanted = RIDES.find { it.label.lowercase() in service.lowercase() }
        if (wanted?.value == CardActions.WAYMO && wanted !in installed) {
            return ToolResult.ask("Waymo isn't installed on this phone.")
        }
        // Uber also works in the browser, so it is there even if neither is installed.
        val choices = wanted?.let(::listOf) ?: installed.ifEmpty { listOf(UBER) }
        val choice = if (choices.size == 1) 0 else ActionCard.NO_CHOICE
        return card(Kind.RIDE, destination, choices = choices, choice = choice)
    }

    fun openApp(name: String): ToolResult {
        val manager = context.packageManager
        val apps = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(manager).toString() to it.activityInfo.packageName }
        val (label, id) = apps.find { it.first.equals(name, ignoreCase = true) }
            ?: apps.filter { it.first.contains(name, ignoreCase = true) }.minByOrNull { it.first.length }
            ?: return ToolResult.ask("I didn't find an app called $name on this phone.")
        return card(Kind.APP, label, value = id)
    }

    fun playMedia(query: String): ToolResult = card(Kind.MEDIA, query)

    fun deviceStatus(): ToolResult {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val disk = StatFs(context.filesDir.path)
        val charge = if (level >= 0 && scale > 0) "${level * PERCENT / scale}%" else "unknown"
        return ToolResult(
            "Battery $charge, ${if (plugged) "charging" else "not charging"}. " +
                "Storage ${gb(disk.availableBytes)} free of ${gb(disk.totalBytes)}. " +
                "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}."
        )
    }

    private fun startWithFallback(quiet: Intent, visible: Intent, reply: String): ToolResult = try {
        context.startActivity(quiet.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ToolResult.done(reply)
    } catch (_: SecurityException) {
        start(visible, reply)
    } catch (_: ActivityNotFoundException) {
        start(visible, reply)
    }

    private fun start(intent: Intent, reply: String): ToolResult = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ToolResult.done(reply)
    } catch (_: ActivityNotFoundException) {
        ToolResult.ask("No app on this phone can do that.")
    } catch (e: SecurityException) {
        Log.w("PhoneActions", "clock intent blocked", e)
        ToolResult.ask("Your phone blocked opening the clock app automatically.")
    }

    private fun describe(route: Route, travel: String, address: String): String {
        val to = listOf(route.to.name, address).filter { it.isNotEmpty() }.joinToString(", ")
        val ends = "From ${route.from.name} to $to"
        val trip = route.trips[travel]
        return if (trip != null) {
            "$ends: ${Lengths.distance(trip.meters)}, ${Lengths.time(trip.seconds)} $travel without traffic, " +
                "arriving around ${trip.arrival} if leaving now."
        } else {
            val straight = Lengths.distance(route.from.distanceTo(route.to))
            "$ends it is $straight in a straight line. " +
                if (travel == "transit") "Your maps app has the transit times." else "I found no route by $travel."
        }
    }

    private fun toPerson(
        kind: Kind,
        who: String,
        found: Contacts.Found,
        detail: String = "",
        text: String? = null
    ): ToolResult = when (found) {
        is Contacts.Found.Problem -> ToolResult.ask(found.text)
        is Contacts.Found.People -> {
            val choices = found.entries.map { person ->
                val label = listOf(person.name.takeIf { !found.isOnePerson }, person.type, person.address)
                ActionCard.Choice(
                    label.filterNot { it.isNullOrEmpty() }.joinToString(" · "),
                    person.address,
                    person.name
                )
            }
            val one = found.entries.first()
            card(
                kind,
                title = if (found.isOnePerson) one.name else "Which $who?",
                detail = detail,
                // A bare number is the title already.
                choices = choices.map { if (one.name == it.value) it.copy(label = "") else it },
                choice = if (found.isOnePerson) 0 else ActionCard.NO_CHOICE,
                text = text
            )
        }
    }

    @Suppress("LongParameterList")
    private fun card(
        kind: Kind,
        title: String,
        detail: String = "",
        choices: List<ActionCard.Choice> = emptyList(),
        choice: Int = 0,
        text: String? = null,
        value: String = ""
    ) = ToolResult.confirm(
        ActionCard(UUID.randomUUID().toString(), kind, title, detail, choices, choice, text, value)
    )

    private fun gb(bytes: Long) = String.format(Locale.US, "%.0f GB", bytes / GIB)

    private companion object {
        val UBER = ActionCard.Choice("Uber", CardActions.UBER)
        val RIDES = listOf(ActionCard.Choice("Waymo", CardActions.WAYMO), UBER)
        val TRAVEL = listOf("drive" to "driving", "transit" to "transit", "walk" to "walking", "bike" to "bicycling")
            .map { (label, value) -> ActionCard.Choice(label, value) }

        /** Beyond this, people mean a flight. */
        const val TRANSIT_M = 800_000.0

        /** Saved in the maps app, unknown here. */
        val OWN_PLACES = setOf("home", "my home", "my house", "work", "my work")
        const val MAX_TIMER_SECONDS = 24 * 60 * 60
        const val PERCENT = 100
        const val GIB = 1024.0 * 1024.0 * 1024.0
    }
}
