package com.pocketdrive.nativebridge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.widget.ImageView
import androidx.exifinterface.media.ExifInterface
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.viewevent.EventDispatcher
import expo.modules.kotlin.views.ExpoView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Hardware-friendly native ImageView supporting pinch-to-zoom, double-tap zoom, pan,
 * EXIF orientation correction, and authenticated HTTP/HTTPS or local file/content URI loading.
 */
class PocketDriveZoomImageView(
  context: Context,
  appContext: AppContext
) : ExpoView(context, appContext) {

  override val shouldUseAndroidLayout: Boolean = true

  val onSingleTap by EventDispatcher<Map<String, Any>>()
  val onZoomChange by EventDispatcher<Map<String, Any>>()

  private val imageView = ImageView(context).apply {
    layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    scaleType = ImageView.ScaleType.MATRIX
  }

  private val matrix = Matrix()
  private val matrixValues = FloatArray(9)
  private val mainHandler = Handler(Looper.getMainLooper())
  private val executor = Executors.newSingleThreadExecutor()

  private var currentUri: String? = null
  private var authToken: String? = null
  private var baseScale = 1f
  private var currentScale = 1f
  private var bitmapWidth = 0
  private var bitmapHeight = 0
  private var lastPan = PointF()
  private var isPanning = false

  private val scaleDetector = ScaleGestureDetector(
    context,
    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScale(detector: ScaleGestureDetector): Boolean {
        val prevScale = currentScale
        val targetScale = (prevScale * detector.scaleFactor).coerceIn(1f, 5f)
        val factor = targetScale / prevScale
        if (factor != 1f) {
          matrix.postScale(factor, factor, detector.focusX, detector.focusY)
          currentScale = targetScale
          constrainMatrix()
          imageView.imageMatrix = matrix
          onZoomChange(mapOf("scale" to currentScale))
        }
        return true
      }
    }
  )

  private val gestureDetector = GestureDetector(
    context,
    object : GestureDetector.SimpleOnGestureListener() {
      override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        onSingleTap(mapOf("x" to e.x, "y" to e.y))
        return true
      }

      override fun onDoubleTap(e: MotionEvent): Boolean {
        if (currentScale > 1.25f) {
          resetToFit()
        } else {
          val target = 2.5f
          val factor = target / currentScale
          matrix.postScale(factor, factor, e.x, e.y)
          currentScale = target
          constrainMatrix()
          imageView.imageMatrix = matrix
          onZoomChange(mapOf("scale" to currentScale))
        }
        return true
      }
    }
  )

  init {
    addView(imageView)
  }

  fun setUri(uri: String?) {
    if (uri == currentUri) return
    currentUri = uri
    currentScale = 1f
    loadBitmap(uri)
  }

  fun setAuthToken(token: String?) {
    if (authToken == token) return
    authToken = token
    if (!currentUri.isNullOrBlank()) {
      loadBitmap(currentUri)
    }
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    if (bitmapWidth > 0 && bitmapHeight > 0) {
      resetToFit()
    }
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    scaleDetector.onScaleEvent(event)
    gestureDetector.onTouchEvent(event)

    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        lastPan.set(event.x, event.y)
        isPanning = false
      }
      MotionEvent.ACTION_MOVE -> {
        if (currentScale > 1.02f && !scaleDetector.isInProgress && event.pointerCount == 1) {
          val dx = event.x - lastPan.x
          val dy = event.y - lastPan.y
          if (dx * dx + dy * dy > 4f) isPanning = true
          if (isPanning) {
            matrix.postTranslate(dx, dy)
            constrainMatrix()
            imageView.imageMatrix = matrix
            parent?.requestDisallowInterceptTouchEvent(true)
          }
          lastPan.set(event.x, event.y)
        }
      }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
        isPanning = false
        parent?.requestDisallowInterceptTouchEvent(false)
      }
    }
    return true
  }

  private fun ScaleGestureDetector.onScaleEvent(event: MotionEvent) {
    onTouchEvent(event)
  }

  private fun loadBitmap(uriStr: String?) {
    if (uriStr.isNullOrBlank()) {
      imageView.setImageBitmap(null)
      return
    }
    val tok = authToken
    executor.execute {
      val bmp = decodeSampledBitmap(uriStr, tok, 2048)
      mainHandler.post {
        if (currentUri != uriStr) return@post
        if (bmp != null) {
          bitmapWidth = bmp.width
          bitmapHeight = bmp.height
          imageView.setImageBitmap(bmp)
          resetToFit()
        }
      }
    }
  }

  private fun resetToFit() {
    val vw = width.toFloat()
    val vh = height.toFloat()
    if (vw <= 0f || vh <= 0f || bitmapWidth <= 0 || bitmapHeight <= 0) return

    baseScale = min(vw / bitmapWidth.toFloat(), vh / bitmapHeight.toFloat())
    currentScale = 1f
    val dx = (vw - bitmapWidth * baseScale) * 0.5f
    val dy = (vh - bitmapHeight * baseScale) * 0.5f
    matrix.reset()
    matrix.postScale(baseScale, baseScale)
    matrix.postTranslate(dx, dy)
    imageView.imageMatrix = matrix
    onZoomChange(mapOf("scale" to 1f))
  }

  private fun constrainMatrix() {
    val vw = width.toFloat()
    val vh = height.toFloat()
    if (vw <= 0f || vh <= 0f || bitmapWidth <= 0 || bitmapHeight <= 0) return

    matrix.getValues(matrixValues)
    val totalScale = matrixValues[Matrix.MSCALE_X]
    val dispW = bitmapWidth * totalScale
    val dispH = bitmapHeight * totalScale

    var tx = matrixValues[Matrix.MTRANS_X]
    var ty = matrixValues[Matrix.MTRANS_Y]

    tx = if (dispW <= vw) (vw - dispW) * 0.5f else min(0f, max(vw - dispW, tx))
    ty = if (dispH <= vh) (vh - dispH) * 0.5f else min(0f, max(vh - dispH, ty))

    matrixValues[Matrix.MTRANS_X] = tx
    matrixValues[Matrix.MTRANS_Y] = ty
    matrix.setValues(matrixValues)
  }

  private fun decodeSampledBitmap(uriStr: String, token: String?, maxDim: Int): Bitmap? {
    return try {
      val bytes: ByteArray? = if (uriStr.startsWith("http://") || uriStr.startsWith("https://")) {
        val conn = (URL(uriStr).openConnection() as HttpURLConnection).apply {
          connectTimeout = 8_000
          readTimeout = 20_000
          if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
        }
        try {
          conn.inputStream.use { it.readBytes() }
        } finally {
          conn.disconnect()
        }
      } else if (uriStr.startsWith("/")) {
        File(uriStr).takeIf { it.exists() }?.readBytes()
      } else if (uriStr.startsWith("file://")) {
        val path = Uri.parse(uriStr).path
        if (path != null) File(path).takeIf { it.exists() }?.readBytes() else null
      } else {
        val uri = Uri.parse(uriStr)
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
      }
      if (bytes == null || bytes.isEmpty()) return null

      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      var sample = 1
      while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
        sample *= 2
      }
      val opts = BitmapFactory.Options().apply { inSampleSize = sample }
      val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null

      val exif = runCatching { ExifInterface(bytes.inputStream()) }.getOrNull()
      val orient = exif?.getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL
      ) ?: ExifInterface.ORIENTATION_NORMAL
      val rotMatrix = Matrix()
      when (orient) {
        ExifInterface.ORIENTATION_ROTATE_90 -> rotMatrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> rotMatrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> rotMatrix.postRotate(270f)
      }
      if (rotMatrix.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, rotMatrix, true)
    } catch (_: Exception) {
      null
    }
  }

  override fun onDetachedFromWindow() {
    super.onDetachedFromWindow()
    executor.shutdownNow()
  }
}
