package com.example.core.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.core.content.ContextCompat
import com.example.feature.attendance.selfie.CapturedSelfieResult
import com.example.feature.attendance.selfie.SelfiePolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure JVM-testable helpers for validating real selfie image bytes, EXIF orientation mapping,
 * SHA-256 hashing, and cache path safety.
 */
object SelfieImageValidator {

  const val MAX_DIMENSION_PX = 1080
  const val TARGET_COMPRESSED_BYTES = 512 * 1024L
  const val SELFIE_CACHE_DIR = "nexhr_selfies"

  private val PLACEHOLDER_MARKERS =
    listOf("placeholder", "mock", "fake", "dummy", "sample", "stub", "not_captured", "demo_avatar")

  fun isPlaceholderPath(path: String?): Boolean {
    val clean = path?.trim().orEmpty()
    if (clean.isEmpty()) return true
    val lower = clean.lowercase()
    return PLACEHOLDER_MARKERS.any { lower.contains(it) }
  }

  fun isValidJpegHeader(bytes: ByteArray): Boolean =
    bytes.size >= 4 &&
      (bytes[0].toInt() and 0xFF) == 0xFF &&
      (bytes[1].toInt() and 0xFF) == 0xD8 &&
      (bytes[2].toInt() and 0xFF) == 0xFF

  fun isValidWebpHeader(bytes: ByteArray): Boolean =
    bytes.size >= 12 &&
      bytes[0] == 'R'.code.toByte() &&
      bytes[1] == 'I'.code.toByte() &&
      bytes[2] == 'F'.code.toByte() &&
      bytes[3] == 'F'.code.toByte() &&
      bytes[8] == 'W'.code.toByte() &&
      bytes[9] == 'E'.code.toByte() &&
      bytes[10] == 'B'.code.toByte() &&
      bytes[11] == 'P'.code.toByte()

  fun isValidImagePayload(
    bytes: ByteArray,
    mimeType: String,
    maxBytes: Long = SelfiePolicy.DEFAULT_MAX_SELFIE_BYTES,
  ): Boolean {
    if (bytes.size < SelfiePolicy.MIN_SELFIE_BYTES || bytes.size > maxBytes) return false
    return when (mimeType.lowercase()) {
      "image/jpeg" -> isValidJpegHeader(bytes)
      "image/webp" -> isValidWebpHeader(bytes)
      else -> false
    }
  }

  fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = CharArray(digest.size * 2)
    val alphabet = "0123456789abcdef"
    for (i in digest.indices) {
      val v = digest[i].toInt() and 0xFF
      hex[i * 2] = alphabet[v ushr 4]
      hex[i * 2 + 1] = alphabet[v and 0x0F]
    }
    return String(hex)
  }

  fun exifOrientationToDegrees(exifOrientation: Int): Int =
    when (exifOrientation) {
      ExifInterface.ORIENTATION_ROTATE_90 -> 90
      ExifInterface.ORIENTATION_ROTATE_180 -> 180
      ExifInterface.ORIENTATION_ROTATE_270 -> 270
      else -> 0
    }

  fun calculateInSampleSize(srcWidth: Int, srcHeight: Int, maxDim: Int = MAX_DIMENSION_PX): Int {
    var sample = 1
    var w = srcWidth
    var h = srcHeight
    while (max(w, h) > maxDim * 2) {
      sample *= 2
      w /= 2
      h /= 2
    }
    return sample.coerceAtLeast(1)
  }

  fun calculateScaledSize(srcWidth: Int, srcHeight: Int, maxDim: Int = MAX_DIMENSION_PX): Pair<Int, Int> {
    if (srcWidth <= 0 || srcHeight <= 0) return 0 to 0
    val longest = max(srcWidth, srcHeight)
    if (longest <= maxDim) return srcWidth to srcHeight
    val ratio = maxDim.toFloat() / longest.toFloat()
    return (srcWidth * ratio).roundToInt().coerceAtLeast(1) to
      (srcHeight * ratio).roundToInt().coerceAtLeast(1)
  }

  fun isSafeCacheSelfieFile(cacheDir: File, candidatePath: String?): Boolean {
    if (candidatePath.isNullOrBlank()) return false
    val allowedRoot = File(cacheDir, SELFIE_CACHE_DIR).canonicalFile
    val target = File(candidatePath).canonicalFile
    return target.path.startsWith(allowedRoot.path + File.separator)
  }
}

/**
 * Hardened CameraX capture controller for NexHR Phase 02C:
 * - Saves temporary verification selfies ONLY inside `cacheDir/nexhr_selfies/`.
 * - Guards against overlapping captures (`AtomicBoolean`).
 * - Normalizes EXIF rotation, downscales to max 1080px, compresses JPEG <= 512 KB.
 * - Computes SHA-256 digest & real dimensions for backend integrity checks.
 * - Cleans up raw temp files & stale cache automatically; stores zero biometric templates.
 */
class CameraCaptureController(private val imageCapture: ImageCapture) {

  private val capturing = AtomicBoolean(false)
  private val ioExecutor = Executors.newSingleThreadExecutor()

  fun captureSelfieResult(
    context: Context,
    previousTempPath: String? = null,
    onCaptured: (CapturedSelfieResult) -> Unit,
    onError: (message: String) -> Unit,
  ) {
    if (!capturing.compareAndSet(false, true)) {
      onError("Pengambilan foto sedang berlangsung. Tunggu sebentar.")
      return
    }
    val appCtx = context.applicationContext
    val mainExecutor = ContextCompat.getMainExecutor(appCtx)
    val selfieDir = File(appCtx.cacheDir, SelfieImageValidator.SELFIE_CACHE_DIR).apply { mkdirs() }
    val rawFile = File(selfieDir, "raw_${System.currentTimeMillis()}.jpg")
    val outputOptions = ImageCapture.OutputFileOptions.Builder(rawFile).build()

    imageCapture.takePicture(
      outputOptions,
      ioExecutor,
      object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
          val processed = runCatching { processAndCompress(appCtx, selfieDir, rawFile) }
          runCatching { rawFile.delete() }
          capturing.set(false)
          processed.fold(
            onSuccess = { result ->
              if (previousTempPath != null && previousTempPath != result.localFilePath) {
                deleteTemporarySelfie(appCtx, previousTempPath)
              }
              mainExecutor.execute { onCaptured(result) }
            },
            onFailure = { err ->
              mainExecutor.execute {
                onError("Gagal memproses foto selfie: ${err.localizedMessage ?: "format tidak valid"}")
              }
            },
          )
        }

        override fun onError(exception: ImageCaptureException) {
          runCatching { rawFile.delete() }
          capturing.set(false)
          mainExecutor.execute {
            onError("Gagal mengambil foto selfie: ${exception.localizedMessage ?: "error kamera"}")
          }
        }
      },
    )
  }

  /** Backward-compatible convenience overload delegating to [captureSelfieResult]. */
  fun captureSelfie(
    context: Context,
    onCaptured: (localPath: String) -> Unit,
    onError: (message: String) -> Unit,
  ) {
    captureSelfieResult(
      context = context,
      onCaptured = { result -> onCaptured(result.localFilePath) },
      onError = onError,
    )
  }

  fun shutdown() {
    ioExecutor.shutdown()
  }

  private fun processAndCompress(
    context: Context,
    selfieDir: File,
    rawFile: File,
  ): CapturedSelfieResult {
    if (!rawFile.exists() || rawFile.length() < SelfiePolicy.MIN_SELFIE_BYTES) {
      error("File foto hasil kamera kosong atau terlalu kecil.")
    }

    val exif = ExifInterface(rawFile.absolutePath)
    val rotationDeg = SelfieImageValidator.exifOrientationToDegrees(
      exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    )

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(rawFile.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
      error("Dimensi gambar kamera tidak valid.")
    }

    val decodeOpts = BitmapFactory.Options().apply {
      inSampleSize = SelfieImageValidator.calculateInSampleSize(bounds.outWidth, bounds.outHeight)
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeFile(rawFile.absolutePath, decodeOpts)
      ?: error("Tidak dapat membaca gambar hasil kamera.")

    var oriented: Bitmap = decoded
    try {
      if (rotationDeg != 0) {
        val matrix = Matrix().apply { postRotate(rotationDeg.toFloat()) }
        oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (oriented !== decoded) decoded.recycle()
      }

      val (tw, th) = SelfieImageValidator.calculateScaledSize(oriented.width, oriented.height)
      val finalBitmap =
        if (tw != oriented.width || th != oriented.height) {
          Bitmap.createScaledBitmap(oriented, tw, th, true).also {
            if (it !== oriented) oriented.recycle()
          }
        } else {
          oriented
        }

      try {
        val outBytes = compressWithinCap(finalBitmap)
        if (!SelfieImageValidator.isValidImagePayload(outBytes, "image/jpeg")) {
          error("Hasil kompresi JPEG tidak valid atau melebihi batas ukuran.")
        }
        val finalFile = File(selfieDir, "selfie_${System.currentTimeMillis()}.jpg")
        FileOutputStream(finalFile).use { it.write(outBytes) }

        cleanupStaleCache(context, maxAgeMs = 60L * 60L * 1000L, keepPath = finalFile.absolutePath)

        return CapturedSelfieResult(
          localFilePath = finalFile.absolutePath,
          mimeType = "image/jpeg",
          fileSizeBytes = outBytes.size.toLong(),
          sha256Hex = SelfieImageValidator.sha256Hex(outBytes),
          widthPx = finalBitmap.width,
          heightPx = finalBitmap.height,
          rotationDegrees = rotationDeg,
          capturedAtEpochMs = System.currentTimeMillis(),
          isFrontCamera = true,
        )
      } finally {
        if (!finalBitmap.isRecycled) finalBitmap.recycle()
      }
    } catch (t: Throwable) {
      if (!oriented.isRecycled) oriented.recycle()
      throw t
    }
  }

  private fun compressWithinCap(bitmap: Bitmap): ByteArray {
    val qualitySteps = intArrayOf(82, 70, 58, 46)
    val stream = ByteArrayOutputStream()
    var last = ByteArray(0)
    for (q in qualitySteps) {
      stream.reset()
      bitmap.compress(Bitmap.CompressFormat.JPEG, q, stream)
      last = stream.toByteArray()
      if (last.size <= SelfieImageValidator.TARGET_COMPRESSED_BYTES) return last
    }
    return last
  }

  companion object {
    fun deleteTemporarySelfie(context: Context, path: String?) {
      if (!SelfieImageValidator.isSafeCacheSelfieFile(context.cacheDir, path)) return
      runCatching { File(path!!).delete() }
    }

    fun cleanupStaleCache(
      context: Context,
      maxAgeMs: Long = 60L * 60L * 1000L,
      keepPath: String? = null,
    ) {
      val dir = File(context.cacheDir, SelfieImageValidator.SELFIE_CACHE_DIR)
      if (!dir.exists()) return
      val cutoff = System.currentTimeMillis() - maxAgeMs
      dir.listFiles()?.forEach { file ->
        if (file.absolutePath != keepPath && file.lastModified() < cutoff) {
          runCatching { file.delete() }
        }
      }
    }
  }
}
