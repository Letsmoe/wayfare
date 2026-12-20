package dev.letsmoe.wayfare.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import dev.letsmoe.wayfare.app.location.LocationTracker
import dev.letsmoe.wayfare.app.scan.QrScanActivity
import dev.letsmoe.wayfare.session.model.LatLon
import dev.letsmoe.wayfare.ui.platform.PermissionState
import dev.letsmoe.wayfare.ui.platform.Platform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The Android side of the UI's [Platform]: camera, permissions, sharing and settings pages.
 * Created by [MainActivity] in onCreate, because activity-result launchers must be registered then.
 */
class AndroidPlatform(
    private val activity: ComponentActivity,
    private val tracker: LocationTracker,
    scope: CoroutineScope,
    private val onPermissionChanged: () -> Unit,
) : Platform {
    override val currentLocation: StateFlow<LatLon?> =
        tracker.location
            .map { point -> point?.let { LatLon(it.latE6, it.lonE6) } }
            .stateIn(scope, SharingStarted.Eagerly, null)

    private val permission = MutableStateFlow(PermissionState.Unknown)
    override val locationPermission: StateFlow<PermissionState> get() = permission

    override val manufacturer: String = Build.MANUFACTURER.orEmpty()

    private var pendingPhoto: CompletableDeferred<Boolean>? = null
    private val photoLauncher =
        activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { taken -> pendingPhoto?.complete(taken) }

    private val permissionLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshPermission()
            onPermissionChanged()
        }

    /** Re-reads the permission; call when the activity resumes (the player may have changed it in settings). */
    fun refreshPermission() {
        permission.value = if (tracker.hasPermission()) PermissionState.Granted else PermissionState.Denied
    }

    override suspend fun takePhoto(): ByteArray? {
        val file = File(activity.cacheDir, "photos/proof.jpg").apply { parentFile?.mkdirs() }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.photos", file)
        val result = CompletableDeferred<Boolean>()
        pendingPhoto = result
        photoLauncher.launch(uri)
        if (!result.await()) return null
        return withContext(Dispatchers.Default) { compress(file) }
    }

    private var pendingScan: CompletableDeferred<String?>? = null
    private val scanLauncher = activity.registerForActivityResult(QrScanActivity.Contract()) { text -> pendingScan?.complete(text) }

    override suspend fun scanQrCode(): String? {
        val result = CompletableDeferred<String?>()
        pendingScan = result
        scanLauncher.launch(Unit)
        return result.await()
    }

    override fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        activity.startActivity(Intent.createChooser(send, null))
    }

    override fun copyToClipboard(text: String) {
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Wayfare", text))
    }

    override fun openUrl(url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    override fun requestLocationPermission() {
        val wanted =
            buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            }
        val missing = wanted.filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            refreshPermission()
            onPermissionChanged()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    override fun openBatterySettings() {
        val packageUri = Uri.parse("package:${activity.packageName}")
        try {
            activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri))
        } catch (_: ActivityNotFoundException) {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
        }
    }

    /** Scales the photo down and re-encodes it: proofs travel inside game events, so they must be small. */
    private fun compress(file: File): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        val scale = MAX_EDGE.toFloat() / maxOf(decoded.width, decoded.height)
        val matrix = Matrix().apply { if (scale < 1f) postScale(scale, scale) }
        rotation(file)?.let { matrix.postRotate(it) }
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        // Re-encoding drops all metadata, including the GPS position the camera may have stored.
        val output = ByteArrayOutputStream()
        upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
        file.delete()
        return output.toByteArray()
    }

    private fun rotation(file: File): Float? =
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> null
        }

    private companion object {
        const val MAX_EDGE = 720
        const val JPEG_QUALITY = 62
    }
}
