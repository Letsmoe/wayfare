package dev.letsmoe.wayfare.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.letsmoe.wayfare.app.WayfareApplication
import dev.letsmoe.wayfare.app.notify.Notifications

/**
 * Keeps the app alive during a game: a foreground service of type `location`, so the process keeps
 * its relay connections, runs timers and automatic answers, and receives position fixes while
 * the screen is off.
 *
 * It must be started while the app is visible (Android forbids starting a location service from
 * the background without ACCESS_BACKGROUND_LOCATION), which is why [startIfNeeded] is called from
 * the activity. If the system kills and restarts it, it keeps syncing; location then needs the
 * background permission or the app to be opened again.
 */
class GameService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val app = application as WayfareApplication
        ServiceCompat.startForeground(
            this,
            Notifications.ONGOING_ID,
            Notifications.ongoing(this, "Syncing with your friends' phones"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
        app.location.start()
        app.resumeGames()
        return START_STICKY
    }

    override fun onDestroy() {
        (application as WayfareApplication).location.stop()
        super.onDestroy()
    }

    companion object {
        /** Starts the service if a game needs it and location may be used; call while visible. */
        fun startIfNeeded(context: Context) {
            val app = context.applicationContext as WayfareApplication
            if (!app.location.hasPermission()) return
            ContextCompat.startForegroundService(context, Intent(context, GameService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GameService::class.java))
        }
    }
}
