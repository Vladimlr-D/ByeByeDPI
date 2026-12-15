package io.github.romanvht.byedpi.benchmark

import android.os.Handler
import android.os.HandlerThread
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@SdkSuppress(minSdkVersion = 23)
class LocalVideoDeviceTest {
    @Test fun ownClipDeliversFramesAndSavesTrace() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        org.junit.Assume.assumeTrue("Stage owned-video.mp4 in files/", File(dir, "owned-video.mp4").isFile)
        val thread = HandlerThread("local-video").apply { start() }
        val completed = CountDownLatch(1)
        try {
            Handler(thread.looper).post {
                LocalVideoProbe(dir) { completed.countDown() }.startPlayback()
            }
            assertTrue(completed.await(16, TimeUnit.SECONDS))
            val lines = File(dir, "local-video-trace.txt").readLines()
            val frames = lines.filter { it.startsWith("frame ") }
            assertTrue(lines.last(), lines.last().startsWith("end END SHORT "))
            assertTrue(frames.size >= 3)
            assertTrue(frames.all { it.endsWith(" 320 180") })
            assertTrue(frames.zipWithNext().all { (a, b) ->
                a.split(" ")[2].toLong() < b.split(" ")[2].toLong()
            })
        } finally {
            thread.quitSafely()
            thread.join(2000)
        }
    }
}
