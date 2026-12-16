package com.mk.vietdub

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mk.vietdub.engine.VideoRenderer
import com.mk.vietdub.engine.VoiceReader
import com.mk.vietdub.engine.VoiceTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.sin

/** Kiểm thử bước ghép video (trộn tiếng + mã hóa AAC + ghép hình), không cần model. */
@RunWith(AndroidJUnit4::class)
class RendererTest {

    @Test
    fun ghepVideoVoiGiongDocGia() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val input = TestSupport.sampleVideo(inst.context, app)
        val inInfo = TestSupport.tracks(app, input)
        assertTrue("video mẫu phải có hình và tiếng", inInfo.hasVideo && inInfo.hasAudio)

        val work = File(app.cacheDir, "render-test").apply { mkdirs() }
        val voiceFile = File(work, "voice.pcm")
        val rate = 22050
        val durationSec = inInfo.durationUs / 1e6
        VoiceTrack(voiceFile, rate, durationSec).use { t ->
            // 2 đoạn "giọng đọc" giả (sóng sin) ở giây 1 và giây 5.
            t.write(1.0, FloatArray(rate) { i -> (0.3 * sin(2 * PI * 300 * i / rate)).toFloat() })
            t.write(5.0, FloatArray(rate) { i -> (0.3 * sin(2 * PI * 500 * i / rate)).toFloat() })
        }

        val out = File(work, "out.mp4")
        var lastProgress = 0f
        val hasVideo = RandomAccessFile(out, "rw").use { raf ->
            raf.setLength(0)
            VoiceReader(voiceFile, rate, VoiceTrack.samplesFor(durationSec, rate)).use { reader ->
                VideoRenderer(app, input, reader, 0.3f, work).render(
                    raf.fd,
                    onProgress = { lastProgress = it },
                    isCancelled = { false },
                )
            }
        }
        assertTrue(hasVideo)
        assertEquals(1f, lastProgress, 0.001f)

        val outInfo = TestSupport.tracks(app, Uri.fromFile(out))
        assertTrue("video ra phải có hình", outInfo.hasVideo)
        assertTrue("video ra phải có tiếng", outInfo.hasAudio)
        assertEquals("audio/mp4a-latm", outInfo.audioMime)
        val diffMs = kotlin.math.abs(outInfo.durationUs - inInfo.durationUs) / 1000
        assertTrue("thời lượng lệch quá nhiều: $diffMs ms", diffMs < 500)
        work.deleteRecursively()
    }
}
