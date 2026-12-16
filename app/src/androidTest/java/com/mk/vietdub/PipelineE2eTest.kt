package com.mk.vietdub

import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Chạy trọn quy trình trên máy ảo: nghe (SenseVoice) → dịch (Google Dịch offline)
 * → đọc thuyết minh (Piper) → ghép video. Video mẫu có lời nói tiếng Anh.
 */
@RunWith(AndroidJUnit4::class)
class PipelineE2eTest {

    @Test
    fun thuyetMinhVideoMauTiengAnh() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        TestSupport.ensureModels(app)
        val input = TestSupport.sampleVideo(inst.context, app)

        AppState.reset("sample.mp4")
        runBlocking {
            Pipeline(app, input, "sample.mp4", RunSettings(threads = 4, language = "")).run()
        }
        val st = AppState.run.value
        Diag.log.value.forEach { Log.i("MkTest", it) }
        Log.i("MkTest", st.report?.text ?: "(không có báo cáo)")
        st.recent.forEach { Log.i("MkTest", "${it.lang} | ${it.text} | ${it.vi}") }

        assertEquals("lỗi: ${st.error}", Stage.DONE, st.stage)
        val report = assertNotNullAndGet(st.report)
        assertTrue("phải nghe được ít nhất 1 câu", report.segments > 0)
        assertTrue(
            "phải có bản dịch tiếng Việt",
            st.recent.any { it.vi.isNotBlank() && !it.vi.startsWith("[") },
        )
        val videoUri = assertNotNullAndGet(st.videoUri)
        val info = TestSupport.tracks(app, Uri.parse(videoUri))
        assertTrue(info.hasVideo && info.hasAudio)
    }

    private fun <T> assertNotNullAndGet(v: T?): T {
        assertNotNull(v)
        return v!!
    }
}
