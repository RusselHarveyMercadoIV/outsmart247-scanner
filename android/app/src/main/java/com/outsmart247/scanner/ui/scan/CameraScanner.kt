package com.outsmart247.scanner.ui.scan

import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import com.outsmart247.scanner.domain.Area
import com.outsmart247.scanner.domain.ScanGate
import com.outsmart247.scanner.domain.imageToView
import com.outsmart247.scanner.domain.validRetailCode
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import android.os.SystemClock
import android.util.Size
import java.util.concurrent.Executors

/** Where the scan frame is on screen, so the camera reads only what's inside it. */
class ScanArea {
    internal var frame: Rect? = null
}

fun Modifier.scanArea(area: ScanArea) = onGloballyPositioned { area.frame = it.boundsInRoot() }

/**
 * Live camera preview that reports the product barcode nearest the middle of [area]'s frame. A code must have a right
 * check digit and be read steadily ([ScanGate]), so misreads and neighboring products don't get through.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun CameraScanner(
    onBarcode: (String) -> Unit,
    modifier: Modifier = Modifier,
    area: ScanArea,
    torchOn: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val callback by rememberUpdatedState(onBarcode)
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val here = remember { ScanArea() }
    val target by rememberUpdatedState(area)
    val slack = 16 * context.resources.displayMetrics.density
    var camera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        var disposed = false
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
            ).build()
        )
        val gate = ScanGate()
        val mainExecutor = ContextCompat.getMainExecutor(context)

        // The preview and the analyzed image are both 4:3, so they show the same part of the world.
        val resolution = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                resolution.setResolutionStrategy(
                    ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                ).build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        analysis.setAnalyzer(analysisExecutor) { proxy ->
            val media = proxy.image
            if (media == null) { proxy.close(); return@setAnalyzer }
            val turned = proxy.imageInfo.rotationDegrees % 180 != 0
            val imageW = if (turned) proxy.height else proxy.width
            val imageH = if (turned) proxy.width else proxy.height
            scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                .addOnSuccessListener(mainExecutor) { codes ->
                    if (disposed) return@addOnSuccessListener
                    val frame = target.frame
                    val view = here.frame
                    if (frame == null || view == null) return@addOnSuccessListener
                    val aim = Area(
                        frame.left - view.left - slack, frame.top - view.top - slack,
                        frame.right - view.left + slack, frame.bottom - view.top + slack,
                    )
                    val value = codes.mapNotNull { code ->
                        val raw = code.rawValue?.takeIf { validRetailCode(it, code.format == Barcode.FORMAT_UPC_E) }
                        val box = code.boundingBox
                        if (raw == null || box == null) return@mapNotNull null
                        val (x, y) = imageToView(box.exactCenterX(), box.exactCenterY(), imageW, imageH, previewView.width, previewView.height)
                        if (aim.contains(x, y)) raw to aim.distance(x, y) else null
                    }.minByOrNull { it.second }?.first ?: return@addOnSuccessListener
                    gate.offer(value, SystemClock.elapsedRealtime())?.let { callback(it) }
                }
                .addOnCompleteListener { proxy.close() }
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().setResolutionSelector(
            ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        ).build()
        var provider: ProcessCameraProvider? = null
        providerFuture.addListener({
            if (disposed) return@addListener
            val p = providerFuture.get()
            provider = p
            preview.also { it.setSurfaceProvider(previewView.surfaceProvider) }
            p.unbindAll()
            camera = p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, mainExecutor)

        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            // Only our own use cases: the next screen may already have opened the camera for itself.
            provider?.unbind(preview, analysis)
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(torchOn, camera) {
        camera?.cameraControl?.enableTorch(torchOn)
    }

    AndroidView(factory = { previewView }, modifier = modifier.scanArea(here))
}
