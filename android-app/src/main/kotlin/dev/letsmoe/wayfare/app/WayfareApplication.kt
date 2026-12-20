package dev.letsmoe.wayfare.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.letsmoe.wayfare.app.location.LocationTracker
import dev.letsmoe.wayfare.app.notify.Notifications
import dev.letsmoe.wayfare.app.notify.TimerAlarms
import dev.letsmoe.wayfare.app.service.GameService
import dev.letsmoe.wayfare.app.storage.AndroidSettings
import dev.letsmoe.wayfare.app.storage.KeystoreCipher
import dev.letsmoe.wayfare.engine.ScriptHostFactory
import dev.letsmoe.wayfare.lua.LuaScriptHost
import dev.letsmoe.wayfare.nostr.KtorRelayTransport
import dev.letsmoe.wayfare.nostr.createRelayHttpClient
import dev.letsmoe.wayfare.session.WayfareCore
import dev.letsmoe.wayfare.session.geodata.CatalogGeoData
import dev.letsmoe.wayfare.session.geodata.OverpassGeoData
import dev.letsmoe.wayfare.storage.SqlGameStore
import dev.letsmoe.wayfare.storage.db.WayfareDatabase
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Cache
import java.util.concurrent.TimeUnit

/** Builds the core once per process and keeps it for the activity and the service. */
class WayfareApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var location: LocationTracker
        private set
    private val ready = CompletableDeferred<WayfareCore>()
    private var visibleActivities = 0

    /** The core, once loaded. */
    suspend fun core(): WayfareCore = ready.await()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        location = LocationTracker(this)
        registerActivityLifecycleCallbacks(VisibilityTracker())
        val cipher = KeystoreCipher()
        val core =
            WayfareCore(
                settings = AndroidSettings(this, cipher),
                store = SqlGameStore(AndroidSqliteDriver(WayfareDatabase.Schema, this, "wayfare.db"), cipher),
                services = AndroidDeviceServices(this, location, TimerAlarms(this)) { visibleActivities > 0 },
                scripts = ScriptHostFactory { LuaScriptHost() },
                transport = KtorRelayTransport(createRelayHttpClient()),
                geoData = CatalogGeoData(geodataClient(), fallback = OverpassGeoData(overpassClient())),
            )
        scope.launch {
            core.load()
            ready.complete(core)
        }
    }

    /** Overpass answers big queries slowly (30 s and more); OkHttp's default 10 s would cut them off. */
    private fun overpassClient(): HttpClient =
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(20, TimeUnit.SECONDS)
                    readTimeout(150, TimeUnit.SECONDS)
                    callTimeout(180, TimeUnit.SECONDS)
                }
            }
        }

    /** Downloads Wayfare's prebuilt map files; the disk cache keeps them between app starts. */
    private fun geodataClient(): HttpClient =
        HttpClient(OkHttp) {
            engine {
                config {
                    cache(Cache(cacheDir.resolve("geodata"), GEODATA_CACHE_BYTES))
                    readTimeout(60, TimeUnit.SECONDS)
                }
            }
        }

    /** Opens every unfinished game so it syncs; called by the service and at app start. */
    fun resumeGames() {
        scope.launch { core().resumeActiveGames() }
    }

    /** Starts or stops the foreground service depending on whether a game is going on. */
    fun updateService() {
        scope.launch {
            if (core().hasActiveGames()) GameService.startIfNeeded(this@WayfareApplication) else GameService.stop(this@WayfareApplication)
        }
    }

    private companion object {
        const val GEODATA_CACHE_BYTES = 64L * 1024 * 1024
    }

    private inner class VisibilityTracker : ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            visibleActivities++
        }

        override fun onActivityPaused(activity: Activity) {
            visibleActivities--
        }

        override fun onActivityCreated(
            activity: Activity,
            savedInstanceState: Bundle?,
        ) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(
            activity: Activity,
            outState: Bundle,
        ) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
