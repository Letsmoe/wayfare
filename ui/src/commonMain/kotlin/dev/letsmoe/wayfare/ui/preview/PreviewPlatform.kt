package dev.letsmoe.wayfare.ui.preview

import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.platform.PermissionState
import dev.letsmoe.wayfare.ui.platform.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Berlin Mitte, where all the canned data is. */
val PreviewCenter = LatLon(52_520_000, 13_405_000)

/** A [Platform] for previews and tests: a fixed location, a canned photo and a log of what was asked. */
class PreviewPlatform(
    location: LatLon? = PreviewCenter,
    permission: PermissionState = PermissionState.Granted,
    override val manufacturer: String = "Xiaomi",
    private val scanned: String? = "wayfare://join#preview",
) : Platform {
    override val currentLocation: StateFlow<LatLon?> = MutableStateFlow(location)
    override val locationPermission: StateFlow<PermissionState> = MutableStateFlow(permission)

    /** What the app asked the phone to do, in order, such as `share: text`. */
    val log = mutableListOf<String>()

    override suspend fun takePhoto(): ByteArray? = PreviewPhoto.bytes

    override suspend fun scanQrCode(): String? = scanned

    override fun share(text: String) {
        log += "share: $text"
    }

    override fun copyToClipboard(text: String) {
        log += "copy: $text"
    }

    override fun openUrl(url: String) {
        log += "open: $url"
    }

    override fun requestLocationPermission() {
        log += "request location permission"
    }

    override fun openBatterySettings() {
        log += "open battery settings"
    }
}
