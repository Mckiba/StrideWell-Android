package com.stridewell.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.stridewell.app.MainActivity

/** Push deep link that opens the goal recap of the `cycle_id` sent alongside it. */
const val RECAP_DEEP_LINK = "goal_recap"

/** Push deep link that opens the ready next plan of the `request_id` sent alongside it. */
const val NEXT_PLAN_DEEP_LINK = "next_plan"

object NotificationHelper {

    private const val CHANNEL_ID = "stridewell_training"
    private const val CHANNEL_NAME = "Training Updates"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    fun showNotification(
        context: Context,
        title: String,
        body: String,
        deepLink: String,
        runId: String? = null,
        planVersionId: String? = null,
        cycleId: String? = null,
        requestId: String? = null,
        notificationId: Int = (cycleId ?: requestId ?: deepLink).hashCode(),
    ) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("deep_link", deepLink)
            putExtra("body", body)
            runId?.let { putExtra("run_id", it) }
            planVersionId?.let { putExtra("plan_version_id", it) }
            cycleId?.let { putExtra("cycle_id", it) }
            requestId?.let { putExtra("request_id", it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }
}
