package dev.letsmoe.wayfare.app.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.letsmoe.wayfare.app.MainActivity
import dev.letsmoe.wayfare.app.R

/** Notification channels and builders. Game alerts are loud; the ongoing-game notice is silent. */
object Notifications {
    const val CHANNEL_GAME = "game"
    const val CHANNEL_TIMERS = "timers"
    const val CHANNEL_ONGOING = "ongoing"
    const val ONGOING_ID = 1

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_GAME, "Game events", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Questions, answers, claims and curses"
                },
                NotificationChannel(CHANNEL_TIMERS, "Timers", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "When a head start, curse or round ends"
                },
                NotificationChannel(CHANNEL_ONGOING, "Game in progress", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps Wayfare connected and sharing your location during a game"
                },
            ),
        )
    }

    fun ongoing(
        context: Context,
        text: String,
    ): Notification =
        NotificationCompat
            .Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Wayfare game in progress")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openApp(context, null))
            .build()

    /** Shows an alert for a game; [key] keeps one notification per event. */
    fun show(
        context: Context,
        channel: String,
        gameId: String,
        key: String,
        title: String,
        text: String,
    ) {
        val granted =
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val notification =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setGroup(gameId)
                .setContentIntent(openApp(context, gameId))
                .build()
        NotificationManagerCompat.from(context).notify(key.hashCode(), notification)
    }

    private fun openApp(
        context: Context,
        gameId: String?,
    ): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { gameId?.let { putExtra(MainActivity.EXTRA_GAME, it) } }
        return PendingIntent.getActivity(
            context,
            gameId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
