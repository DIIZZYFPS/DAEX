package com.daex.android.framework.desk

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.daex.android.DaexApplication

/** Handles inline Approve / Deny taps from [DeskCompanionService] notifications. */
class DeskApprovalReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
        val approve = when (intent.action) {
            ACTION_APPROVE -> true
            ACTION_DENY -> false
            else -> null
        }
        val app = context.applicationContext as? DaexApplication
        if (requestId == null || approve == null || app == null) return
        app.container.deskViewModel.decide(requestId, approve = approve)
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (notifId != -1) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notifId)
        }
    }

    companion object {
        const val ACTION_APPROVE = "com.daex.android.action.DESK_APPROVE"
        const val ACTION_DENY = "com.daex.android.action.DESK_DENY"
        const val EXTRA_REQUEST_ID = "request_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
