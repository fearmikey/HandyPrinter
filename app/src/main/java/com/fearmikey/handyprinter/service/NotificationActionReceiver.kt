package com.fearmikey.handyprinter.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives taps on the ongoing print notification's buttons (not exported; only the app's own
 * immutable PendingIntents reach it) and hands them to the running [PrintMonitorService], which
 * owns the printer connections. Taps while the service isn't running are dropped.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val printerId = intent.getStringExtra(EXTRA_PRINTER) ?: return
        val action = intent.getStringExtra(EXTRA_ACTION)?.let { name -> NotifAction.entries.firstOrNull { it.name == name } } ?: return
        PrintMonitorService.onNotificationAction(printerId, action)
    }

    companion object {
        const val ACTION = "com.fearmikey.handyprinter.NOTIFICATION_ACTION"
        const val EXTRA_PRINTER = "printer"
        const val EXTRA_ACTION = "action"
    }
}
