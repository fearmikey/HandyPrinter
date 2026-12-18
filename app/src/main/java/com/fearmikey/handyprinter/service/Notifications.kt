package com.fearmikey.handyprinter.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fearmikey.handyprinter.MainActivity
import com.fearmikey.handyprinter.R

object Notifications {
    const val CHANNEL_MONITOR = "monitor"
    const val CHANNEL_EVENTS = "events"
    const val ID_MONITOR = 1

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONITOR,
                context.getString(R.string.notif_channel_monitor),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.notif_channel_monitor_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_EVENTS,
                context.getString(R.string.notif_channel_events),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.notif_channel_events_desc) }
        )
    }

    fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * A button on the ongoing notification. Immutable, explicit (own receiver only), and unique
     * per printer + action: the request code and the data URI both carry them, so two printers'
     * buttons never replace each other's intents.
     */
    fun actionIntent(context: Context, printerId: String, action: NotifAction): PendingIntent = PendingIntent.getBroadcast(
        context,
        ACTION_REQUEST_BASE + (printerId.hashCode() and 0xFFFF) * NotifAction.entries.size + action.ordinal,
        Intent(context, NotificationActionReceiver::class.java)
            .setAction(NotificationActionReceiver.ACTION)
            .setData(Uri.Builder().scheme("handyprinter").authority("notification-action").appendPath(printerId).appendPath(action.name).build())
            .putExtra(NotificationActionReceiver.EXTRA_PRINTER, printerId)
            .putExtra(NotificationActionReceiver.EXTRA_ACTION, action.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private const val ACTION_REQUEST_BASE = 0x100000

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun postEvent(context: Context, id: Int, title: String, text: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_printer)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
        }
    }
}
