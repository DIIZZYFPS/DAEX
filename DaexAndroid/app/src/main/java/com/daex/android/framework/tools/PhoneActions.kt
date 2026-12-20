package com.daex.android.framework.tools

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import java.time.ZoneId
import java.util.Locale

/**
 * What the action tools do, through Android's own intents. Nothing here sends, calls, books or
 * pays: each opens the right app with everything filled in, and the user finishes there. Timers
 * and alarms are the exception, being harmless and easy to undo.
 *
 * `confirm` shows the user what is about to open and waits for a yes.
 */
@Suppress("TooManyFunctions") // one per tool
class PhoneActions(
    private val context: Context,
    private val contacts: Contacts,
    private val confirm: suspend (toolName: String, what: String) -> Boolean
) {
    suspend fun navigate(destination: String, mode: String): ToolResult {
        val travel = when (mode.lowercase()) {
            "walking", "walk", "on foot" -> "walking"
            "transit", "bus", "train", "subway", "metro", "public transport" -> "transit"
            "bicycling", "cycling", "bike" -> "bicycling"
            else -> "driving"
        }
        val link = Uri.parse("https://www.google.com/maps/dir/").buildUpon()
            .appendQueryParameter("api", "1")
            .appendQueryParameter("destination", destination)
            .appendQueryParameter("travelmode", travel)
            .build()
        return open(
            "navigate",
            "$travel directions to $destination",
            Intent(Intent.ACTION_VIEW, link),
            "Opened $travel directions to $destination."
        )
    }

    suspend fun findPlaces(query: String): ToolResult = open(
        "find_places",
        "a map of $query nearby",
        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(query)}")),
        "Opened a map of $query near you."
    )

    suspend fun phoneCall(who: String): ToolResult = withContact(contacts.phone(who)) { person ->
        open(
            "phone_call",
            "the dialler for ${describe(person)}",
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", person.address, null)),
            "The dialler is open for ${describe(person)}. Press call to start."
        )
    }

    suspend fun sendMessage(who: String, text: String): ToolResult = withContact(contacts.phone(who)) { person ->
        open(
            "send_message",
            "a text to ${describe(person)}: \"$text\"",
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", person.address, null)).putExtra("sms_body", text),
            "Your text to ${person.name} is written. Press send if it looks right."
        )
    }

    suspend fun sendEmail(to: String, subject: String, body: String): ToolResult = withContact(
        contacts.email(to)
    ) { person ->
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(person.address))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        open(
            "send_email",
            "an email to ${describe(person)}: \"$subject\"",
            intent,
            "Your email to ${person.name} is written. Press send if it looks right."
        )
    }

    fun setAlarm(time: String, label: String, tonight: Boolean): ToolResult {
        val given = ToolTimes.time(time) ?: return ToolResult("error: time must be 24-hour HH:MM, like 06:30.")
        val at = if (tonight) ToolTimes.evening(given) else given
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (label.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        return start(intent, "Alarm for ${ToolTimes.say(at)} sent to your clock app.")
    }

    fun setTimer(length: String): ToolResult {
        val seconds = ToolTimes.length(length) ?: 0
        if (seconds !in 1..MAX_TIMER_SECONDS) {
            return ToolResult("error: length must be like 12 minutes or 90 seconds, at most 24 hours.")
        }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return start(intent, "Timer for ${ToolTimes.sayLength(seconds)} sent to your clock app.")
    }

    suspend fun createEvent(title: String, start: String): ToolResult {
        val at = ToolTimes.dateTime(start) ?: return ToolResult("error: start must look like 2026-01-31T14:00.")
        val begin = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + HOUR_MS)
        val what = "\"$title\" on ${ToolTimes.say(at)}"
        return open("create_event", "a new calendar event: $what", intent, "$what is filled in. Press save to keep it.")
    }

    suspend fun requestRide(destination: String, service: String): ToolResult {
        val waymo = context.packageManager.getLaunchIntentForPackage(WAYMO)
        val uber = context.packageManager.getLaunchIntentForPackage(UBER)
        val wanted = service.lowercase()
        return when {
            "waymo" in wanted && waymo == null -> ToolResult.ask("Waymo isn't installed on this phone.")
            "waymo" !in wanted && "uber" !in wanted && waymo != null && uber != null ->
                ToolResult.ask("Waymo or Uber?")
            "waymo" in wanted || ("uber" !in wanted && uber == null && waymo != null) -> {
                // Waymo publishes no link that takes a destination, so it is ready to paste.
                open(
                    "request_ride",
                    "Waymo, with $destination copied to paste",
                    checkNotNull(waymo),
                    "Opened Waymo. I copied $destination: paste it as your destination."
                ) { copy(destination) }
            }
            else -> {
                val link = Uri.parse("https://m.uber.com/ul/").buildUpon()
                    .appendQueryParameter("action", "setPickup")
                    .appendQueryParameter("pickup", "my_location")
                    .appendQueryParameter("dropoff[nickname]", destination)
                    .appendQueryParameter("dropoff[formatted_address]", destination)
                    .build()
                open(
                    "request_ride",
                    "Uber, to $destination",
                    Intent(Intent.ACTION_VIEW, link),
                    "Opened Uber for a ride to $destination. Check it there before you book."
                )
            }
        }
    }

    @Suppress("ReturnCount")
    suspend fun openApp(name: String): ToolResult {
        val manager = context.packageManager
        val apps = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(manager).toString() to it.activityInfo.packageName }
        val (label, id) = apps.find { it.first.equals(name, ignoreCase = true) }
            ?: apps.filter { it.first.contains(name, ignoreCase = true) }.minByOrNull { it.first.length }
            ?: return ToolResult.ask("I didn't find an app called $name on this phone.")
        val intent = manager.getLaunchIntentForPackage(id) ?: return ToolResult.ask("$label can't be opened.")
        return open("open_app", label, intent, "Opened $label.")
    }

    suspend fun playMedia(query: String): ToolResult = open(
        "play_media",
        "your music app to play $query",
        Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, query),
        "Asked your music app to play $query."
    )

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

    private suspend fun open(
        tool: String,
        what: String,
        intent: Intent,
        reply: String,
        first: () -> Unit = {
        }
    ): ToolResult {
        if (!confirm(tool, "Open $what")) return ToolResult.done("Okay, I didn't open it.")
        first()
        return start(intent, reply)
    }

    private fun start(intent: Intent, reply: String): ToolResult = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ToolResult.done(reply)
    } catch (_: ActivityNotFoundException) {
        ToolResult.ask("No app on this phone can do that.")
    }

    private suspend fun withContact(found: Contacts.Found, then: suspend (Contacts.Entry) -> ToolResult): ToolResult =
        when (found) {
            is Contacts.Found.One -> then(found.entry)
            is Contacts.Found.Problem -> ToolResult.ask(found.text)
        }

    private fun describe(person: Contacts.Entry) =
        if (person.name == person.address) person.address else "${person.name} (${person.address})"

    private fun copy(text: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("destination", text))
    }

    private fun gb(bytes: Long) = String.format(Locale.US, "%.0f GB", bytes / GIB)

    private companion object {
        const val WAYMO = "com.waymo.carapp"
        const val UBER = "com.ubercab"
        const val MAX_TIMER_SECONDS = 24 * 60 * 60
        const val HOUR_MS = 60L * 60 * 1000
        const val PERCENT = 100
        const val GIB = 1024.0 * 1024.0 * 1024.0
    }
}
