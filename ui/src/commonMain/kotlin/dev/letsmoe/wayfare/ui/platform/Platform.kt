package dev.letsmoe.wayfare.ui.platform

import dev.letsmoe.wayfare.session.model.LatLon
import kotlinx.coroutines.flow.StateFlow

/** Whether the app may read the phone's location. */
enum class PermissionState {
    /** Not known yet, for example before the first check. */
    Unknown,
    Granted,

    /** Not granted. Asking again may or may not show the system dialog. */
    Denied,
}

/**
 * What shared code cannot do by itself: the phone's sensors, camera, share sheet and settings
 * pages. The Android app implements it; previews and tests use `PreviewPlatform`.
 *
 * View models keep a reference to it, so an implementation must not hold on to an Activity.
 * The suspending functions return null when the player cancels, and may throw when the phone has
 * no camera or no scanner.
 */
interface Platform {
    /** The phone's last known position, or null while there is none (no permission, no fix yet). */
    val currentLocation: StateFlow<LatLon?>

    val locationPermission: StateFlow<PermissionState>

    /** The phone's maker as Android reports it (`Build.MANUFACTURER`), for the battery guide. */
    val manufacturer: String

    /** Opens the camera and returns the picture as JPEG, or null if the player cancelled. */
    suspend fun takePhoto(): ByteArray?

    /** Opens a QR scanner and returns the code's text, or null if the player cancelled. */
    suspend fun scanQrCode(): String?

    /** Opens the system share sheet with [text]. */
    fun share(text: String)

    fun copyToClipboard(text: String)

    fun openUrl(url: String)

    /** Shows the system location permission dialog, or the app's settings page if it cannot. */
    fun requestLocationPermission()

    /** Opens the system's battery settings for this app. */
    fun openBatterySettings()
}
