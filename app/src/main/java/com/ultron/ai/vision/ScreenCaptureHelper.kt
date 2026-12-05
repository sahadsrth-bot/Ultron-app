package com.ultron.ai.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.content.Intent
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

object ScreenCaptureHelper {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureWidth = 720
    private var captureHeight = 1280
    private var lastCapturedBase64: String? = null

    private val _isArmed = MutableStateFlow(false)
    val isArmed: StateFlow<Boolean> = _isArmed.asStateFlow()

    fun startProjection(context: Context, resultCode: Int, data: Intent): Boolean {
        stopProjection()
        return runCatching {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mgr.getMediaProjection(resultCode, data) ?: return false

            val metrics = context.resources.displayMetrics
            val rawW = metrics.widthPixels.coerceAtLeast(360)
            val rawH = metrics.heightPixels.coerceAtLeast(640)
            val maxDim = 1080f
            val scale = (maxDim / maxOf(rawW, rawH)).coerceAtMost(1f)
            captureWidth = (rawW * scale).roundToInt().coerceAtLeast(360)
            captureHeight = (rawH * scale).roundToInt().coerceAtLeast(360)

            val handler = Handler(Looper.getMainLooper())
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopProjection()
                }
            }, handler)

            val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
            val display = projection.createVirtualDisplay(
                "UltronScreenVision",
                captureWidth,
                captureHeight,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            mediaProjection = projection
            imageReader = reader
            virtualDisplay = display
            lastCapturedBase64 = null
            _isArmed.value = true
            true
        }.getOrElse {
            stopProjection()
            false
        }
    }

    suspend fun captureFrameBase64(): String? = withContext(Dispatchers.Default) {
        val reader = imageReader ?: return@withContext null

        var image: Image? = runCatching { reader.acquireLatestImage() }.getOrNull()
        if (image == null) {
            delay(180)
            image = runCatching { reader.acquireLatestImage() }.getOrNull()
        }

        if (image == null) {
            return@withContext lastCapturedBase64
        }

        val encoded = runCatching {
            image.use { img ->
                val plane = img.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * captureWidth
                val paddedWidth = captureWidth + rowPadding / pixelStride

                val rawBitmap = Bitmap.createBitmap(paddedWidth, captureHeight, Bitmap.Config.ARGB_8888)
                rawBitmap.copyPixelsFromBuffer(buffer)

                val cropped = if (paddedWidth != captureWidth) {
                    Bitmap.createBitmap(rawBitmap, 0, 0, captureWidth, captureHeight).also {
                        rawBitmap.recycle()
                    }
                } else {
                    rawBitmap
                }

                val out = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, 78, out)
                cropped.recycle()
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }.getOrNull()

        if (!encoded.isNullOrBlank()) {
            lastCapturedBase64 = encoded
        }
        encoded ?: lastCapturedBase64
    }

    fun stopProjection() {
        _isArmed.value = false
        lastCapturedBase64 = null
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }
}
