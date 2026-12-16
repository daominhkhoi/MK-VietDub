package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageLockTest {

    private fun seg(dur: Double, lang: String, text: String = "x") = Segment(0, 0.0, dur, text, lang)

    @Test
    fun `chon ngon ngu noi nhieu nhat, cau ngan nhan nham khong anh huong`() {
        val segs = listOf(
            seg(4.0, "en"), seg(3.0, "en"), seg(0.4, "ja", "カあ?"), seg(5.0, "en"), seg(0.5, "ja"),
        )
        assertEquals("en", LanguageLock.choose(segs))
    }

    @Test
    fun `bo qua cau khong co chu va ngon ngu khong ho tro`() {
        val segs = listOf(seg(10.0, "nospeech"), seg(9.0, "ja", "..."), seg(1.0, "zh", "你好"))
        assertEquals("zh", LanguageLock.choose(segs))
        assertNull(LanguageLock.choose(listOf(seg(5.0, "nospeech"))))
    }

    @Test
    fun `nhan biet cau rong`() {
        assertTrue(LanguageLock.isEmptyText("  "))
        assertTrue(LanguageLock.isEmptyText("?!"))
        assertTrue(!LanguageLock.isEmptyText("Hi"))
    }
}
