package dev.letsmoe.wayfare.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.lifecycle.lifecycleScope
import dev.letsmoe.wayfare.session.WayfareCore
import dev.letsmoe.wayfare.ui.WayfareApp

/** The single activity: hosts the shared UI and turns invite links into the join flow. */
class MainActivity : ComponentActivity() {
    private lateinit var platform: AndroidPlatform
    private val invite = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the system bars need light icons whatever the phone's theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val app = application as WayfareApplication
        platform =
            AndroidPlatform(this, app.location, lifecycleScope) {
                app.location.start()
                app.updateService()
            }
        invite.value = inviteFrom(intent)
        // Every game is about places; ask up front (with notifications) rather than mid-setup.
        if (savedInstanceState == null && !app.location.hasPermission()) platform.requestLocationPermission()
        setContent {
            val core by produceState<WayfareCore?>(null) { value = app.core() }
            val pendingInvite by invite
            core?.let { WayfareApp(it, platform, pendingInvite) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        inviteFrom(intent)?.let { invite.value = it }
    }

    override fun onResume() {
        super.onResume()
        val app = application as WayfareApplication
        platform.refreshPermission()
        // Location while the app is open; the foreground service keeps it going during a game.
        app.location.start()
        app.resumeGames()
        app.updateService()
    }

    /** The whole invite link (`wayfare://join#…` or the web link); the core parses both. */
    private fun inviteFrom(intent: Intent?): String? = intent?.data?.takeIf { it.fragment != null }?.toString()

    companion object {
        const val EXTRA_GAME = "game"
    }
}
