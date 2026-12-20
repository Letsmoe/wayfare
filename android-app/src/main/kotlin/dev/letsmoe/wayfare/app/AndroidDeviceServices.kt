package dev.letsmoe.wayfare.app

import android.content.Context
import android.os.Build
import android.os.SystemClock
import dev.letsmoe.wayfare.app.location.LocationTracker
import dev.letsmoe.wayfare.app.notify.Notifications
import dev.letsmoe.wayfare.app.notify.TimerAlarms
import dev.letsmoe.wayfare.engine.GeoPoint
import dev.letsmoe.wayfare.session.DeviceServices
import dev.letsmoe.wayfare.session.TimerAlert
import dev.letsmoe.wayfare.session.model.FeedEntry
import kotlinx.coroutines.flow.StateFlow

/**
 * The phone side of the core: corrected time, location, notifications and timer alarms.
 *
 * Time: event order follows the phones' clocks, so a phone with a wrong clock would misplace its
 * actions. Android 13+ knows network time; the difference to the system clock is applied to every
 * reading and refreshed once a minute.
 */
class AndroidDeviceServices(
    private val context: Context,
    private val tracker: LocationTracker,
    private val alarms: TimerAlarms,
    private val isAppVisible: () -> Boolean,
) : DeviceServices {
    private var offset = 0L
    private var offsetCheckedAt = Long.MIN_VALUE

    override fun now(): Long {
        val system = System.currentTimeMillis()
        if (system - offsetCheckedAt > OFFSET_REFRESH_MS) {
            offsetCheckedAt = system
            offset = networkOffset(system)
        }
        return system + offset
    }

    override val location: StateFlow<GeoPoint?> get() = tracker.location

    override fun notify(
        gameId: String,
        gameName: String,
        entry: FeedEntry,
    ) {
        // The open app shows the feed itself; notifications are for when the phone is in a pocket.
        if (isAppVisible()) return
        Notifications.show(context, Notifications.CHANNEL_GAME, gameId, "$gameId/${entry.id}", entry.title ?: gameName, entry.text)
    }

    override fun scheduleTimerAlerts(
        gameId: String,
        gameName: String,
        timers: List<TimerAlert>,
    ) {
        alarms.schedule(gameId, gameName, timers)
    }

    private fun networkOffset(system: Long): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return 0
        return runCatching { SystemClock.currentNetworkTimeClock().millis() - system }
            .getOrDefault(0)
            .takeIf { kotlin.math.abs(it) < MAX_PLAUSIBLE_OFFSET_MS } ?: 0
    }

    private companion object {
        const val OFFSET_REFRESH_MS = 60_000L
        const val MAX_PLAUSIBLE_OFFSET_MS = 24 * 3_600_000L
    }
}
