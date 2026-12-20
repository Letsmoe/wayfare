package dev.letsmoe.wayfare.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import dev.letsmoe.wayfare.session.TimerAlert

/**
 * Alarm-backed timer alerts: the backup for when the process sleeps or was killed. While the
 * foreground service runs, the session's own feed notifications usually arrive first; the alarm
 * still fires, and the receiver shows the timer only once per key.
 *
 * Manufacturer battery managers can delay or drop even exact alarms; see the battery guide.
 */
class TimerAlarms(
    private val context: Context,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val scheduled = mutableMapOf<String, List<TimerAlert>>()

    fun schedule(
        gameId: String,
        gameName: String,
        timers: List<TimerAlert>,
    ) {
        scheduled[gameId].orEmpty().forEach { alarms.cancel(pendingIntent(gameId, gameName, it)) }
        scheduled[gameId] = timers
        timers.forEach { timer ->
            val intent = pendingIntent(gameId, gameName, timer)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.at, intent)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.at, intent)
            }
        }
    }

    private fun pendingIntent(
        gameId: String,
        gameName: String,
        timer: TimerAlert,
    ): PendingIntent {
        val intent =
            Intent(context, TimerAlarmReceiver::class.java)
                .setAction("dev.letsmoe.wayfare.TIMER/${timer.id}")
                .putExtra(TimerAlarmReceiver.EXTRA_GAME, gameId)
                .putExtra(TimerAlarmReceiver.EXTRA_NAME, gameName)
                .putExtra(TimerAlarmReceiver.EXTRA_LABEL, timer.label)
                .putExtra(TimerAlarmReceiver.EXTRA_KEY, "$gameId/${timer.id}")
        return PendingIntent.getBroadcast(
            context,
            (gameId + timer.id).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val gameId = intent.getStringExtra(EXTRA_GAME) ?: return
        Notifications.show(
            context,
            Notifications.CHANNEL_TIMERS,
            gameId,
            intent.getStringExtra(EXTRA_KEY) ?: gameId,
            intent.getStringExtra(EXTRA_NAME) ?: "Wayfare",
            "Time is up: ${intent.getStringExtra(EXTRA_LABEL).orEmpty()}",
        )
    }

    companion object {
        const val EXTRA_GAME = "game"
        const val EXTRA_NAME = "name"
        const val EXTRA_LABEL = "label"
        const val EXTRA_KEY = "key"
    }
}
