package com.mk.vietdub

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mk.vietdub.engine.JobStore
import com.mk.vietdub.engine.Segment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Video đã nghe + dịch xong từ lần trước: chạy lại phải bỏ qua 2 bước đó và làm tiếp. */
@RunWith(AndroidJUnit4::class)
class PipelineResumeTest {

    @Test
    fun lamTiepVideoDaNgheVaDich() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        TestSupport.ensureModels(app)
        val input = TestSupport.sampleVideo(inst.context, app)
        val size = File(input.path!!).length()
        val dir = Pipeline.jobDir(app, input.toString(), size)
        dir.deleteRecursively()
        JobStore(dir).apply {
            videoSec = 20.0
            listened = true
            translated = true
            saveSegments(listOf(Segment(0, 1.0, 3.0, "Hello there.", "en", "Xin chào các bạn.")))
            saveMeta()
        }
        assertEquals("đã nghe và dịch xong", Pipeline.pendingLabel(app, input))

        AppState.reset("sample.mp4")
        runBlocking {
            Pipeline(app, input, "sample.mp4", RunSettings(threads = 4)).run()
        }
        val st = AppState.run.value
        val log = Diag.log.value
        log.forEach { Log.i("MkTest", it) }
        assertEquals("lỗi: ${st.error}", Stage.DONE, st.stage)
        assertTrue(log.any { it.contains("Bỏ qua bước nghe") })
        assertTrue(log.any { it.contains("Bỏ qua bước dịch") })
        assertEquals(1, st.report?.segments)
        assertFalse("xong thì xóa tiến độ đã lưu", dir.exists())
        assertTrue(History.load(app).any { it.videoName == "sample.mp4" })
    }
}
