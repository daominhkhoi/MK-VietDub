package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class JobStoreTest {

    @Test
    fun `luu va doc lai cau thoai ke ca ky tu dac biet`() {
        val segs = listOf(
            Segment(0, 1.5, 3.25, "Hello\tworld\nnew line \\ slash", "en", "Xin chào"),
            Segment(1, 4.0, 5.0, "こんにちは", "ja", ""),
        )
        val back = JobStore.decode(JobStore.encode(segs))
        assertEquals(segs, back)
    }

    @Test
    fun `luu tien do va doc lai sau khi mo lai`() {
        val dir = Files.createTempDirectory("job").toFile()
        val a = JobStore(dir)
        a.videoSec = 600.5
        a.listened = true
        a.translated = true
        a.spokenCount = 42
        a.spokenPrevEnd = 123.4
        a.voiceRate = 22050
        a.saveMeta()
        a.saveSegments(listOf(Segment(0, 0.0, 1.0, "Hi", "en", "Chào")))

        val b = JobStore(dir)
        assertEquals(600.5, b.videoSec, 1e-9)
        assertTrue(b.listened && b.translated)
        assertEquals(42, b.spokenCount)
        assertEquals(123.4, b.spokenPrevEnd, 1e-9)
        assertEquals(22050, b.voiceRate)
        assertEquals("Chào", b.loadSegments()[0].vi)
        assertEquals("đã đọc thuyết minh 42 câu", b.progressLabel())
        b.delete()
        assertTrue(!dir.exists())
    }

    @Test
    fun `khoa khac nhau khi video khac nhau`() {
        val k1 = JobStore.keyFor("content://a/1", 100)
        assertEquals(k1, JobStore.keyFor("content://a/1", 100))
        assertNotEquals(k1, JobStore.keyFor("content://a/1", 101))
        assertEquals(16, k1.length)
    }
}
