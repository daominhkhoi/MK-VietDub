package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceMergeTest {

    private fun seg(start: Double, end: Double, text: String, lang: String = "en") =
        Segment(0, start, end, text, lang)

    @Test
    fun `ghep doan bi cat giua cau`() {
        val out = SentenceMerge.merge(
            listOf(
                seg(1.0, 2.0, "The tribal chieftain called"),
                seg(2.3, 3.5, "for the boy."),
                seg(5.0, 6.0, "And gave him gold."),
            ),
        )
        assertEquals(2, out.size)
        assertEquals("The tribal chieftain called for the boy.", out[0].text)
        assertEquals(1.0, out[0].startSec, 0.0)
        assertEquals(3.5, out[0].endSec, 0.0)
        assertEquals(1, out[1].index)
    }

    @Test
    fun `khong ghep khi da het cau, nghi lau, khac tieng hoac qua dai`() {
        assertEquals(2, SentenceMerge.merge(listOf(seg(0.0, 1.0, "Hello."), seg(1.1, 2.0, "Hi"))).size)
        assertEquals(2, SentenceMerge.merge(listOf(seg(0.0, 1.0, "Hello"), seg(3.0, 4.0, "there"))).size)
        assertEquals(2, SentenceMerge.merge(listOf(seg(0.0, 1.0, "Hello"), seg(1.1, 2.0, "こんにちは", "ja"))).size)
        assertEquals(2, SentenceMerge.merge(listOf(seg(0.0, 10.0, "Long"), seg(10.2, 16.0, "more"))).size)
    }

    @Test
    fun `tieng Nhat Trung ghep khong co dau cach`() {
        val out = SentenceMerge.merge(listOf(seg(0.0, 1.0, "今日は", "ja"), seg(1.2, 2.0, "いい天気です。", "ja")))
        assertEquals("今日はいい天気です。", out.single().text)
    }

    @Test
    fun `nhan biet dau ket cau`() {
        assertTrue(SentenceMerge.endsSentence("Really?"))
        assertTrue(SentenceMerge.endsSentence("好的。"))
        assertTrue(SentenceMerge.endsSentence("He said \"go.\""))
        assertFalse(SentenceMerge.endsSentence("and then"))
        assertFalse(SentenceMerge.endsSentence(""))
    }
}
