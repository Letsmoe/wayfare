package dev.letsmoe.wayfare.app.scan

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import dev.letsmoe.wayfare.ui.icons.WayfareIcons
import dev.letsmoe.wayfare.ui.theme.WayfareTheme
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A full-screen camera that reads one QR code and returns its text (see [Contract]). Decoding uses
 * ZXing's core library on the camera's brightness plane, so it needs no Google Play Services.
 */
class QrScanActivity : ComponentActivity() {
    private val analysis: ExecutorService = Executors.newSingleThreadExecutor()
    private val done = AtomicBoolean(false)
    private val denied = mutableStateOf(false)

    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> denied.value = !granted }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0), navigationBarStyle = SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!granted) permission.launch(Manifest.permission.CAMERA)
        setContent {
            WayfareTheme {
                val isDenied by denied
                Box(Modifier.fillMaxSize()) {
                    if (isDenied) {
                        Text(
                            "Wayfare needs the camera to scan the code. Allow it in the app's settings, or paste the invite instead.",
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center).padding(32.dp),
                        )
                    } else {
                        AndroidView(factory = { context -> PreviewView(context).also(::startCamera) }, modifier = Modifier.fillMaxSize())
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(VIEWFINDER_DP.dp)
                                .border(3.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(20.dp)),
                        )
                        Text(
                            "Point the camera at the QR code in the game's lobby.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(32.dp),
                        )
                    }
                    IconButton(onClick = ::finish, modifier = Modifier.statusBarsPadding().padding(8.dp)) {
                        Icon(WayfareIcons.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }
    }

    /** Starts the preview and the analysis as soon as there is a camera permission. */
    private fun startCamera(view: PreviewView) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                // The permission prompt from onCreate is still open; start once it is answered.
                view.postDelayed({ startCameraWhenAllowed(view) }, RETRY_MILLIS)
                return@addListener
            }
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val analyzer =
                ImageAnalysis
                    .Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(analysis, ::analyze) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analyzer)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startCameraWhenAllowed(view: PreviewView) {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        when {
            granted -> startCamera(view)
            !denied.value && !isFinishing -> view.postDelayed({ startCameraWhenAllowed(view) }, RETRY_MILLIS)
        }
    }

    private fun analyze(image: ImageProxy) {
        image.use {
            if (done.get()) return
            val text = decode(it) ?: return
            if (done.compareAndSet(false, true)) {
                runOnUiThread {
                    setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
                    finish()
                }
            }
        }
    }

    /** The QR code in the frame's brightness plane, if one can be read. */
    private fun decode(image: ImageProxy): String? {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        // Rows may be padded: the row stride is the real width of the data.
        val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: NotFoundException) {
            null
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }

    private val reader =
        MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
        }

    override fun onDestroy() {
        analysis.shutdown()
        super.onDestroy()
    }

    /** Opens the scanner; the result is the code's text, or null if the player closed it. */
    class Contract : ActivityResultContract<Unit, String?>() {
        override fun createIntent(
            context: Context,
            input: Unit,
        ): Intent = Intent(context, QrScanActivity::class.java)

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): String? = intent?.getStringExtra(EXTRA_TEXT)?.takeIf { resultCode == Activity.RESULT_OK }
    }

    private companion object {
        const val EXTRA_TEXT = "text"
        const val VIEWFINDER_DP = 260
        const val RETRY_MILLIS = 300L
    }
}
