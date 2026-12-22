package com.daex.android.framework.cards

import android.Manifest
import android.app.PendingIntent
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.daex.android.framework.cards.ActionCard.Kind
import com.daex.android.framework.cards.ActionCard.State
import com.daex.android.framework.tools.Maps
import com.daex.android.framework.tools.RuntimePermissions
import com.daex.android.framework.tools.ToolTimes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Does what a card says, after the user confirmed it. Returns the card with what really happened. */
fun interface CardPerformer {
    suspend fun perform(card: ActionCard): ActionCard

    /** Looks up what an information card shows for its newly picked choice. */
    suspend fun choose(card: ActionCard): ActionCard = card
}

/**
 * Calls and texts happen from DAEX itself when the user allows that; without the permission they
 * are handed to the phone's own app, filled in. Everything else opens the right app.
 */
@Suppress("TooManyFunctions") // one per kind
class CardActions(
    private val context: Context,
    private val permissions: RuntimePermissions,
    private val maps: Maps = Maps(context)
) : CardPerformer {

    override suspend fun choose(card: ActionCard): ActionCard {
        val mode = card.picked?.value ?: return card
        return card.copy(route = card.route?.let { maps.withTrip(it, mode) })
    }

    @Suppress("CyclomaticComplexMethod") // one branch per card kind
    override suspend fun perform(card: ActionCard): ActionCard = try {
        when (card.kind) {
            Kind.CALL -> call(card)
            Kind.TEXT -> text(card)
            Kind.EMAIL -> open(
                card,
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                    .putExtra(Intent.EXTRA_EMAIL, arrayOf(address(card)))
                    .putExtra(Intent.EXTRA_SUBJECT, card.detail)
                    .putExtra(Intent.EXTRA_TEXT, card.text),
                "Opened your mail app with the email to ${card.about}. It isn't sent until you send it there."
            )
            Kind.DIRECTIONS -> open(card, directions(card), "Opened directions to ${card.title}.")
            Kind.PLACES -> open(
                card,
                Intent(Intent.ACTION_VIEW, Uri.parse(placeLink(card))),
                "Opened a map of ${card.title} near you."
            )
            Kind.RIDE -> ride(card)
            Kind.EVENT -> open(card, event(card), "Opened your calendar with the event filled in. Save it there.")
            Kind.TIMER -> timer(card)
            Kind.WEATHER -> card
            Kind.APP -> openApp(card)
            Kind.MEDIA -> open(
                card,
                Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    .putExtra(SearchManager.QUERY, card.title),
                "Asked your music app to play ${card.title}."
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        Log.w("CardActions", "${card.kind} failed", e)
        card.failed("That didn't work: ${e.message ?: e.javaClass.simpleName}")
    }

    private suspend fun call(card: ActionCard): ActionCard {
        val number = Uri.fromParts("tel", address(card), null)
        // Android doesn't let an app call an emergency number itself.

        @Suppress("DEPRECATION")
        val isEmergency = PhoneNumberUtils.isEmergencyNumber(address(card))
        return if (!isEmergency && permissions.has(Manifest.permission.CALL_PHONE)) {
            open(card, Intent(Intent.ACTION_CALL, number), "Started a call to ${card.about}.")
        } else {
            open(card, Intent(Intent.ACTION_DIAL, number), "Opened the dialler for ${card.about}. Press call there.")
        }
    }

    private suspend fun text(card: ActionCard): ActionCard {
        val message = card.text.orEmpty()
        if (!permissions.has(Manifest.permission.SEND_SMS)) {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", address(card), null))
                .putExtra("sms_body", message)
            return open(card, intent, "Opened your messages app with the text to ${card.about}. Press send there.")
        }
        return when (send(address(card), message)) {
            true -> card.done("Sent the text to ${card.about}.")
            false -> card.failed("The text to ${card.about} wasn't sent. Check your signal and try again.")
            null -> card.done("Gave the text to your phone to send, but it hasn't confirmed. Check your messages app.")
        }
    }

    /** Whether the network took the message; null if the phone never said. */
    private suspend fun send(number: String, message: String): Boolean? {
        val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
        val parts = manager.divideMessage(message)
        val action = "${context.packageName}.SMS_SENT.${UUID.randomUUID()}"
        val left = AtomicInteger(parts.size)
        val sent = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (resultCode != android.app.Activity.RESULT_OK) sent.complete(false)
                if (left.decrementAndGet() == 0) sent.complete(true)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val reports = parts.indices.map { part ->
                val intent = Intent(action).setPackage(context.packageName)
                PendingIntent.getBroadcast(context, part, intent, PendingIntent.FLAG_IMMUTABLE)
            }
            manager.sendMultipartTextMessage(number, null, parts, ArrayList(reports), null)
            return withTimeoutOrNull(SENT_TIMEOUT_MS) { sent.await() }
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    /** The place that was picked, or a search for all of them. */
    private fun placeLink(card: ActionCard): String {
        val spot = card.places?.getOrNull(card.choice)?.spot ?: return "geo:0,0?q=${Uri.encode(card.title)}"
        return "geo:0,0?q=${spot.latitude},${spot.longitude}(${Uri.encode(spot.name)})"
    }

    private fun directions(card: ActionCard) = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://www.google.com/maps/dir/").buildUpon()
            .appendQueryParameter("api", "1")
            .appendQueryParameter("destination", card.route?.to?.let { "${it.latitude},${it.longitude}" } ?: card.title)
            .apply {
                // From somewhere other than here.
                card.route?.from?.takeIf { it.name != Spot.HERE }?.let {
                    appendQueryParameter("origin", "${it.latitude},${it.longitude}")
                }
            }
            .appendQueryParameter("travelmode", card.picked?.value ?: "driving")
            .build()
    )

    private fun event(card: ActionCard): Intent {
        val begin = card.value.toLong()
        return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, card.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + HOUR_MS)
    }

    @Suppress("ReturnCount")
    private fun timer(card: ActionCard): ActionCard {
        val seconds = card.value.toIntOrNull() ?: ToolTimes.length(card.title)
            ?: return card.failed("Couldn't read that timer length.")
        val label = card.detail.trim()
        fun timerIntent(skipUi: Boolean) = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            .apply { if (label.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, label) }
        val duration = ToolTimes.sayLength(seconds)
        val started = "Timer set for $duration in your clock app."
        val opened = "Opened your clock app with a timer for $duration."
        return try {
            context.startActivity(timerIntent(skipUi = true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            card.done(started)
        } catch (_: SecurityException) {
            // Some OEM clock apps block silent EXTRA_SKIP_UI; fall back to opening the clock UI.
            open(card, timerIntent(skipUi = false), opened)
        } catch (_: ActivityNotFoundException) {
            open(card, timerIntent(skipUi = false), opened)
        }
    }

    @Suppress("ReturnCount")
    private suspend fun ride(card: ActionCard): ActionCard {
        val destination = card.title
        if (card.picked?.value == WAYMO) {
            val waymo = context.packageManager.getLaunchIntentForPackage(WAYMO)
                ?: return card.failed("Waymo isn't installed any more.")
            // Waymo publishes no link that takes a destination, so it is ready to paste.
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("destination", destination))
            return open(card, waymo, "Opened Waymo and copied $destination. Paste it there, then book.")
        }
        // Uber Universal Links prefill reliably when dropoff coordinates are included; geocode first
        // and fall back to text-only if offline or unresolved.
        val resolved = runCatching { maps.find(destination, null) }.getOrNull()
        val link = Uri.parse("https://m.uber.com/ul/").buildUpon()
            .appendQueryParameter("action", "setPickup")
            .appendQueryParameter("pickup", "my_location")
            .apply {
                if (resolved != null) {
                    appendQueryParameter("dropoff[latitude]", resolved.spot.latitude.toString())
                    appendQueryParameter("dropoff[longitude]", resolved.spot.longitude.toString())
                    appendQueryParameter("dropoff[nickname]", resolved.spot.name.ifBlank { destination })
                    appendQueryParameter("dropoff[formatted_address]", resolved.address.ifBlank { destination })
                } else {
                    appendQueryParameter("dropoff[nickname]", destination)
                    appendQueryParameter("dropoff[formatted_address]", destination)
                }
            }
            .build()
        return open(card, Intent(Intent.ACTION_VIEW, link), "Opened Uber to $destination. Check it and book there.")
    }

    private fun openApp(card: ActionCard): ActionCard {
        val intent = context.packageManager.getLaunchIntentForPackage(card.value)
            ?: return card.failed("${card.title} can't be opened.")
        return open(card, intent, "Opened ${card.title}.")
    }

    private fun open(card: ActionCard, intent: Intent, outcome: String): ActionCard = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        card.done(outcome)
    } catch (_: ActivityNotFoundException) {
        card.failed("No app on this phone can do that.")
    }

    private fun address(card: ActionCard) = checkNotNull(card.picked) { "nobody was picked" }.value

    private fun ActionCard.done(outcome: String) = copy(state = State.DONE, outcome = outcome)
    private fun ActionCard.failed(outcome: String) = copy(state = State.FAILED, outcome = outcome)

    companion object {
        const val WAYMO = "com.waymo.carapp"
        const val UBER = "com.ubercab"
        private const val SENT_TIMEOUT_MS = 30_000L
        private const val HOUR_MS = 60L * 60 * 1000
    }
}
