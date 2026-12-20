package com.pocketnode.client.ui

import android.annotation.SuppressLint
import android.hardware.Camera
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * Minimal in-app QR scanner using the legacy Camera API + ZXing (already a
 * project dependency for QR generation). No extra camera libraries required.
 * Scans the Agent app's pairing QR or a plain connect URL.
 */
@Suppress("DEPRECATION")
@Composable
fun QrScannerView(onResult: (String) -> Unit, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            val surfaceView = SurfaceView(context)
            var camera: Camera? = null
            var lastDecodeMs = 0L
            var delivered = false
            val reader = MultiFormatReader()
            val hints = mapOf(DecodeHintType.TRY_HARDER to true)

            val holderCallback = object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    try {
                        val cam = Camera.open().also { camera = it }
                        val params = cam.parameters
                        val sizes = params.supportedPreviewSizes
                        val best = sizes.minByOrNull { kotlin.math.abs(it.width - 640) + kotlin.math.abs(it.height - 480) }
                        if (best != null) {
                            params.setPreviewSize(best.width, best.height)
                        }
                        try { params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE } catch (_: Exception) {}
                        cam.parameters = params
                        cam.setDisplayOrientation(90)
                        cam.setPreviewDisplay(holder)
                        cam.setPreviewCallback { data, _ ->
                            val now = System.currentTimeMillis()
                            if (delivered || data == null || now - lastDecodeMs < 250) return@setPreviewCallback
                            lastDecodeMs = now
                            try {
                                val w = cam.parameters.previewSize.width
                                val h = cam.parameters.previewSize.height
                                val source = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
                                val bitmap = BinaryBitmap(HybridBinarizer(source))
                                val result = reader.decode(bitmap, hints)
                                val text = result?.text
                                if (!text.isNullOrBlank()) {
                                    delivered = true
                                    cam.setPreviewCallback(null)
                                    // Callback is on the camera thread; Compose state
                                    // updates from the caller are thread-safe enough here,
                                    // but hop to main via the view's handler for safety.
                                    surfaceView.post { onResult(text) }
                                }
                            } catch (_: Exception) {
                                // No QR in this frame yet — keep scanning.
                            }
                        }
                        cam.startPreview()
                    } catch (_: Exception) {
                        // Camera unavailable (permission/emulator) — user can paste instead.
                    }
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    try {
                        camera?.stopPreview()
                        camera?.release()
                    } catch (_: Exception) {
                        // already released
                    }
                    camera = null
                }
            }
            surfaceView.holder.addCallback(holderCallback)
            surfaceView
        },
    )
}
