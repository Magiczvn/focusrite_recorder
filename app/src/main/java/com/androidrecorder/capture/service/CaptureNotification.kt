package com.androidrecorder.capture.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.drawable.Icon
import com.androidrecorder.capture.MainActivity
import com.androidrecorder.capture.R

/** The ongoing notification shown while a capture runs, with a stop action. */
internal object CaptureNotification {
    const val ID = 1
    private const val CHANNEL_ID = "capture"
    private const val REQUEST_OPEN = 0
    private const val REQUEST_STOP = 1

    fun build(service: Service): Notification {
        service.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                service.getString(R.string.notification_channel_capture),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val open = PendingIntent.getActivity(
            service,
            REQUEST_OPEN,
            Intent(service, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            service,
            REQUEST_STOP,
            Intent(service, CaptureService::class.java).setAction(CaptureService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(service, R.drawable.ic_stat_capture),
            service.getString(R.string.notification_action_stop),
            stop,
        ).build()
        return Notification.Builder(service, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_capture)
            .setContentTitle(service.getString(R.string.notification_capture_title))
            .setContentText(service.getString(R.string.notification_capture_text))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(stopAction)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}
