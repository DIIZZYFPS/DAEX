package com.daex.android.framework.desk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.daex.android.DaexApplication
import com.daex.android.MainActivity
import com.daex.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Lightweight background companion for DAEX Desk: keeps the Portal WebSocket alive while the app
 * isn't open so tool-approval requests and finished tasks arrive in the notification shade with
 * one-tap Approve / Deny actions.
 */
@Suppress("TooManyFunctions")
class DeskCompanionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val postedApprovals = mutableMapOf<String, Int>()
    private var wasBusy = false

    private val manager: NotificationManager
        get() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override fun onCreate() {
        super.onCreate()
        createChannels()
        val container = (application as DaexApplication).container
        val desk = container.deskViewModel
        startInForeground(buildOngoingNotification(desk.link.value, desk.address.value))
        desk.acquireLink()
        observeDesk()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        val container = (application as DaexApplication).container
        container.deskViewModel.releaseLink()
        postedApprovals.values.forEach { manager.cancel(it) }
        postedApprovals.clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun observeDesk() {
        val container = (application as DaexApplication).container
        val desk = container.deskViewModel

        scope.launch {
            combine(desk.link, desk.address) { link, addr -> link to addr }.collect { (link, addr) ->
                manager.notify(ONGOING_NOTIFICATION_ID, buildOngoingNotification(link, addr))
            }
        }

        scope.launch {
            combine(desk.approvals, container.isActivityForeground) { approvals, fg -> approvals to fg }
                .collect { (approvals, foreground) ->
                    syncApprovalNotifications(approvals, foreground)
                }
        }

        scope.launch {
            desk.isBusy.collect { busy ->
                val finishedInBackground = wasBusy && !busy &&
                    !container.isActivityForeground.value &&
                    desk.approvals.value.isEmpty()
                wasBusy = busy
                if (finishedInBackground) {
                    postFinishedNotification(desk.address.value)
                }
            }
        }
    }

    private fun syncApprovalNotifications(approvals: List<DeskApprovals.Request>, foreground: Boolean) {
        val activeIds = approvals.mapTo(mutableSetOf()) { it.id }
        val stale = postedApprovals.keys.filter { it !in activeIds || foreground }
        stale.forEach { id ->
            postedApprovals.remove(id)?.let { manager.cancel(it) }
        }
        if (foreground) return
        approvals.forEach { req ->
            if (!req.sent && req.id !in postedApprovals) {
                val notifId = APPROVAL_ID_BASE + (req.id.hashCode() and ID_MASK)
                postedApprovals[req.id] = notifId
                manager.notify(notifId, buildApprovalNotification(req, notifId))
            }
        }
    }

    private fun startInForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                ONGOING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(ONGOING_NOTIFICATION_ID, notification)
        }
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ongoing = NotificationChannel(
            CHANNEL_LINK,
            "DAEX Desk link",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps DAEX connected to your desktop in the background"
            setShowBadge(false)
        }
        val alerts = NotificationChannel(
            CHANNEL_APPROVALS,
            "DAEX Desk approvals & tasks",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Tool approval requests and completed desktop runs"
        }
        manager.createNotificationChannel(ongoing)
        manager.createNotificationChannel(alerts)
    }

    private fun buildOngoingNotification(link: DeskLink, address: String): Notification {
        val host = address.substringBefore('.').ifBlank { "desktop" }
        val text = when (link) {
            is DeskLink.Following -> "watching $host"
            is DeskLink.Connecting -> "connecting to $host…"
            is DeskLink.Retrying -> "reconnecting to $host…"
            is DeskLink.Refused -> "waiting for approval on $host"
            DeskLink.Off -> "no desktop configured"
        }
        return NotificationCompat.Builder(this, CHANNEL_LINK)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle("DAEX Desk")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openDeskIntent())
            .build()
    }

    private fun buildApprovalNotification(request: DeskApprovals.Request, notifId: Int): Notification {
        val who = request.worker?.name?.let { "$it · " }.orEmpty()
        val title = "Approve ${who}${request.tool}?"
        val expanded = buildString {
            append(request.summary)
            if (request.detail.isNotBlank()) {
                append("\n")
                append(request.detail.take(DETAIL_PREVIEW_CHARS))
            }
        }
        val approveIntent = decisionIntent(DeskApprovalReceiver.ACTION_APPROVE, request.id, notifId)
        val denyIntent = decisionIntent(DeskApprovalReceiver.ACTION_DENY, request.id, notifId)

        return NotificationCompat.Builder(this, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle(title)
            .setContentText(request.summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openDeskIntent())
            .addAction(0, "Approve", approveIntent)
            .addAction(0, "Deny", denyIntent)
            .build()
    }

    private fun postFinishedNotification(address: String) {
        val host = address.substringBefore('.').ifBlank { "desktop" }
        val notif = NotificationCompat.Builder(this, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle("ICARUS finished on $host")
            .setContentText("Tap to view the result in DAEX Desk")
            .setAutoCancel(true)
            .setContentIntent(openDeskIntent())
            .build()
        manager.notify(FINISHED_NOTIFICATION_ID, notif)
    }

    private fun openDeskIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_PLACE, MainActivity.PLACE_DESK)
        }
        return PendingIntent.getActivity(
            this,
            REQ_OPEN_DESK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun decisionIntent(action: String, requestId: String, notifId: Int): PendingIntent {
        val intent = Intent(this, DeskApprovalReceiver::class.java).apply {
            this.action = action
            putExtra(DeskApprovalReceiver.EXTRA_REQUEST_ID, requestId)
            putExtra(DeskApprovalReceiver.EXTRA_NOTIFICATION_ID, notifId)
        }
        val code = notifId * ACTION_CODE_MULTIPLIER + if (action == DeskApprovalReceiver.ACTION_APPROVE) 1 else 2
        return PendingIntent.getBroadcast(
            this,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_LINK = "daex_desk_link"
        const val CHANNEL_APPROVALS = "daex_desk_approvals"
        private const val ONGOING_NOTIFICATION_ID = 4101
        private const val FINISHED_NOTIFICATION_ID = 4102
        private const val APPROVAL_ID_BASE = 5000
        private const val ID_MASK = 0x7FFF
        private const val REQ_OPEN_DESK = 4100
        private const val DETAIL_PREVIEW_CHARS = 320
        private const val ACTION_CODE_MULTIPLIER = 4

        fun sync(context: Context, enabled: Boolean) {
            val intent = Intent(context, DeskCompanionService::class.java)
            if (enabled) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.stopService(intent)
            }
        }
    }
}
