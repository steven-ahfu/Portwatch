package com.ahfu.portwatch.util

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ahfu.portwatch.MainActiviy
import com.ahfu.portwatch.R

object NotificationHelper {
    /** CPU/memory limits: informational, can wait. */
    const val CHANNEL_ID = "threshold_alerts"

    /** A container died or went unhealthy: this is the one worth interrupting for. */
    const val CHANNEL_STATE = "container_state"

    /**
     * Whether an alert posted right now would actually surface.
     *
     * The runtime permission is only half of it: notifications can also be
     * switched off for the whole app in system settings, in which case notify()
     * succeeds silently and the user is left believing alerts are armed.
     */
    fun canNotify(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * [colorRes] tints the small icon and app name in the shade. Brand semantics:
     * gold for anything over threshold or unhealthy, foam for informational posts.
     */
    fun notify(
        context: Context,
        alert: ThresholdEvaluator.Alert,
        channelId: String = CHANNEL_ID,
        colorRes: Int = R.color.pw_gold,
    ) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActiviy::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_portwatch)
            .setColor(ContextCompat.getColor(context, colorRes))
            .setContentTitle(alert.title)
            .setContentText(alert.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(alert.key.hashCode(), notification)
        } catch (e: SecurityException) {
            // permission revoked between check and notify — drop the alert
        }
    }
}
