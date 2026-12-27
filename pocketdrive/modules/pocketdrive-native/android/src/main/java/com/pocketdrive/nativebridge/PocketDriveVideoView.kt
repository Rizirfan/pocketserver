package com.pocketdrive.nativebridge

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.viewevent.EventDispatcher
import expo.modules.kotlin.views.ExpoView
import org.json.JSONObject
import java.io.File

/**
 * Native Media3 ExoPlayer view for Pock Drive cinema movie/video playback with HTTP Range
 * streaming, optional auth headers, speed control, resize mode, and resume seeking.
 */
@OptIn(UnstableApi::class)
class PocketDriveVideoView(
  context: Context,
  appContext: AppContext
) : ExpoView(context, appContext) {

  override val shouldUseAndroidLayout: Boolean = true

  val onStatus by EventDispatcher<Map<String, Any?>>()
  val onTap by EventDispatcher<Map<String, Any>>()

  private val httpFactory = DefaultHttpDataSource.Factory()
    .setAllowCrossProtocolRedirects(true)
    .setConnectTimeoutMs(8_000)
    .setReadTimeoutMs(30_000)

  private val loadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMs(15_000, 60_000, 1_000, 2_000)
    .setBackBuffer(10_000, true)
    .build()

  private val player: ExoPlayer = ExoPlayer.Builder(context)
    .setLoadControl(loadControl)
    .setMediaSourceFactory(
      DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
    )
    .build()

  private val playerView: PlayerView = PlayerView(context).apply {
    layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    useController = false
    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    player = this@PocketDriveVideoView.player
  }

  private val handler = Handler(Looper.getMainLooper())
  private var currentUri: String? = null
  private var desiredPaused = false
  private var pendingInitialSeekMs: Long = 0L
  private var initialSeekApplied = false

  private val tapDetector = GestureDetector(
    context,
    object : GestureDetector.SimpleOnGestureListener() {
      override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        onTap(mapOf("x" to e.x, "y" to e.y))
        return true
      }
    }
  )

  private val progressTicker = object : Runnable {
    override fun run() {
      emitStatus()
      if (player.isPlaying) {
        handler.postDelayed(this, 300L)
      }
    }
  }

  init {
    addView(playerView)
    player.addListener(object : Player.Listener {
      override fun onIsPlayingChanged(isPlaying: Boolean) {
        emitStatus()
        handler.removeCallbacks(progressTicker)
        if (isPlaying) {
          handler.post(progressTicker)
        }
      }

      override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY && !initialSeekApplied && pendingInitialSeekMs > 0L) {
          initialSeekApplied = true
          player.seekTo(pendingInitialSeekMs)
        }
        emitStatus()
      }

      override fun onPlayerError(error: PlaybackException) {
        onStatus(
          mapOf(
            "isPlaying" to false,
            "positionMs" to player.currentPosition.coerceAtLeast(0L),
            "durationMs" to player.duration.coerceAtLeast(0L),
            "isBuffering" to false,
            "error" to (error.message ?: "Video playback failed")
          )
        )
      }
    })
  }

  fun setUri(uri: String?) {
    if (uri == currentUri) return
    currentUri = uri
    initialSeekApplied = false
    if (uri.isNullOrBlank()) {
      player.stop()
      player.clearMediaItems()
      return
    }
    val parsedUri = if (uri.startsWith("/")) Uri.fromFile(File(uri)) else Uri.parse(uri)
    player.setMediaItem(MediaItem.fromUri(parsedUri))
    player.prepare()
    player.playWhenReady = !desiredPaused
  }

  fun setPaused(paused: Boolean) {
    desiredPaused = paused
    player.playWhenReady = !paused
    if (paused) {
      player.pause()
    } else if (player.playbackState == Player.STATE_ENDED) {
      player.seekTo(0L)
      player.play()
    } else {
      player.play()
    }
  }

  fun setSeekToMs(positionMs: Double?) {
    if (positionMs == null || positionMs < 0) return
    val pos = positionMs.toLong()
    if (!initialSeekApplied && player.playbackState != Player.STATE_READY) {
      pendingInitialSeekMs = pos
    } else {
      player.seekTo(pos)
      emitStatus()
    }
  }

  fun setPlaybackSpeed(speed: Float?) {
    val safe = (speed ?: 1f).coerceIn(0.5f, 2.5f)
    player.playbackParameters = PlaybackParameters(safe)
  }

  fun setFitCover(cover: Boolean) {
    playerView.resizeMode = if (cover) {
      AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
      AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
  }

  fun setHeadersJson(headersJson: String?) {
    if (headersJson.isNullOrBlank()) return
    try {
      val json = JSONObject(headersJson)
      val headers = mutableMapOf<String, String>()
      val keys = json.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        headers[k] = json.optString(k, "")
      }
      httpFactory.setDefaultRequestProperties(headers)
      // Re-prepare if uri arrived before headersJson
      val activeUri = currentUri
      if (!activeUri.isNullOrBlank() && (activeUri.startsWith("http://") || activeUri.startsWith("https://"))) {
        val pos = player.currentPosition.coerceAtLeast(0L)
        player.setMediaItem(MediaItem.fromUri(Uri.parse(activeUri)))
        player.prepare()
        if (pos > 0L) player.seekTo(pos)
        player.playWhenReady = !desiredPaused
      }
    } catch (_: Exception) {
      // Ignore malformed headers JSON.
    }
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    tapDetector.onTouchEvent(event)
    return true
  }

  override fun onDetachedFromWindow() {
    super.onDetachedFromWindow()
    handler.removeCallbacks(progressTicker)
    player.release()
  }

  private fun emitStatus() {
    onStatus(
      mapOf(
        "isPlaying" to player.isPlaying,
        "positionMs" to player.currentPosition.coerceAtLeast(0L),
        "durationMs" to player.duration.coerceAtLeast(0L),
        "isBuffering" to (player.playbackState == Player.STATE_BUFFERING),
        "ended" to (player.playbackState == Player.STATE_ENDED),
        "error" to null
      )
    )
  }
}
