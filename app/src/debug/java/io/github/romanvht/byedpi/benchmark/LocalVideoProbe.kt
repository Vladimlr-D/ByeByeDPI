package io.github.romanvht.byedpi.benchmark

import android.graphics.ImageFormat
import android.media.ImageReader
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileInputStream

/** Call only on the owning looper. Fixed local file, silent offscreen playback. */
@RequiresApi(23)
internal class LocalVideoProbe(private val directory: File, private val interruption: String?,
                               private val done: (File) -> Unit) {
    private val handler = Handler(checkNotNull(Looper.myLooper()))
    private val player = MediaPlayer()
    private val reader = ImageReader.newInstance(320, 180, ImageFormat.PRIVATE, 3)
    private val trace = LocalVideoTrace()
    private val start = SystemClock.elapsedRealtime()
    private val events = StringBuilder("LOCAL_ANDROID_OFFSCREEN qualified=false\n")
    private var closed = false
    private var frames = 0
    private fun elapsed() = SystemClock.elapsedRealtime() - start

    fun startPlayback() {
        reader.setOnImageAvailableListener({ source ->
            if (!closed) guarded {
                source.acquireNextImage()?.use { image ->
                    val now = elapsed()
                    val timestamp = image.timestamp / 1_000_000L
                    trace.frame(now, timestamp, image.width, image.height)
                    events.appendLine("frame $now $timestamp ${image.width} ${image.height}")
                    frames++
                    if (frames == 3 && interruption != null) {
                        trace.interrupt(interruption)
                        events.appendLine("command $now $interruption")
                        if (interruption == "PAUSE") {
                            player.pause()
                            handler.postDelayed({ if (!closed) guarded {
                                trace.interrupt("PAUSE")
                                events.appendLine("resume ${elapsed()}")
                                player.start()
                            } }, 1300)
                        } else {
                            player.seekTo(2000)
                        }
                    }
                }
            }
        }, handler)
        player.setOnInfoListener { _, what, _ ->
            if (!closed) {
                events.appendLine("info ${elapsed()} $what")
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> trace.buffer(true)
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> trace.buffer(false)
                }
            }
            true
        }
        player.setOnSeekCompleteListener {
            if (!closed) {
                trace.interrupt("SEEK")
                events.appendLine("seekComplete ${elapsed()}")
            }
        }
        player.setOnVideoSizeChangedListener { _, width, height ->
            if (!closed) events.appendLine("videoSize ${elapsed()} $width $height")
        }
        player.setOnErrorListener { _, what, extra ->
            events.appendLine("error $what $extra")
            finish("PLAYER_ERROR", true)
            true
        }
        player.setOnPreparedListener { if (!closed) guarded { it.start() } }
        player.setOnCompletionListener { finish("END", false) }
        handler.postDelayed({ finish("TIMEOUT", true) }, 12_000)
        guarded {
            FileInputStream(File(directory, "owned-video.mp4")).use { player.setDataSource(it.fd) }
            player.setVolume(0f, 0f)
            player.setSurface(reader.surface)
            player.prepareAsync()
        }
    }

    private fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (failure: Exception) {
            finish(failure.javaClass.simpleName, true)
        }
    }

    private fun finish(reason: String, failed: Boolean) {
        if (closed) return
        closed = true
        handler.removeCallbacksAndMessages(null)
        player.release()
        reader.close()
        if (failed) trace.error()
        events.appendLine("end $reason ${trace.status} frames=$frames firstMs=${trace.firstMs} surfaceDeltaMs=${trace.progressMs}")
        val output = File(directory, "local-video-${interruption ?: "SHORT"}.txt")
        output.writeText(events.toString())
        done(output)
    }
}
