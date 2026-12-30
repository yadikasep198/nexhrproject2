package com.example.feature.attendance.presentation

import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.camera.CameraCaptureController

/**
 * Isolated lifecycle-aware CameraX front preview binding Preview + ImageCapture.
 * - Verifies physical front camera availability (never substitutes a placeholder or back camera).
 * - Uses `LocalView.current.display?.rotation` (API 24–37+ safe) for accurate orientation.
 * - Safely unbinds camera resources & shuts down capture executor in `DisposableEffect`.
 */
@Composable
fun CameraPreviewView(
  modifier: Modifier = Modifier,
  onReady: (CameraCaptureController) -> Unit,
  onError: (String) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val view = LocalView.current
  val latestOnReady by rememberUpdatedState(onReady)
  val latestOnError by rememberUpdatedState(onError)

  var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
  var activeController by remember { mutableStateOf<CameraCaptureController?>(null) }
  var isDisposed by remember { mutableStateOf(false) }

  DisposableEffect(lifecycleOwner) {
    isDisposed = false
    onDispose {
      isDisposed = true
      runCatching { boundProvider?.unbindAll() }
      activeController?.shutdown()
      activeController = null
    }
  }

  AndroidView(
    modifier = modifier,
    factory = { ctx ->
      val previewView = PreviewView(ctx).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
      }
      val providerFuture = ProcessCameraProvider.getInstance(ctx)
      providerFuture.addListener(
        {
          if (isDisposed) return@addListener
          runCatching {
            val cameraProvider = providerFuture.get()
            if (isDisposed) return@addListener
            if (!cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
              latestOnError("Kamera depan tidak tersedia pada perangkat ini.")
              return@addListener
            }
            val displayRotation = view.display?.rotation ?: Surface.ROTATION_0
            val preview =
              Preview.Builder()
                .setTargetRotation(displayRotation)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            val imageCapture =
              ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setJpegQuality(82)
                .setTargetRotation(displayRotation)
                .build()

            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(
              lifecycleOwner,
              CameraSelector.DEFAULT_FRONT_CAMERA,
              preview,
              imageCapture,
            )
            boundProvider = cameraProvider
            val controller = CameraCaptureController(imageCapture)
            activeController = controller
            latestOnReady(controller)
          }.onFailure { err ->
            if (!isDisposed) {
              latestOnError("Kamera depan tidak tersedia: ${err.localizedMessage ?: "tidak dapat diakses"}")
            }
          }
        },
        ContextCompat.getMainExecutor(context),
      )
      previewView
    },
  )
}
