package com.mk.vietdub.engine

import com.mk.vietdub.Pipeline
import org.junit.Assert.assertEquals
import org.junit.Test

class SrtTest {

    @Test
    fun `dinh dang thoi gian SRT`() {
        assertEquals("00:00:00,000", Srt.time(0.0))
        assertEquals("00:01:05,250", Srt.time(65.25))
        assertEquals("01:40:00,000", Srt.time(6000.0))
        assertEquals("00:00:00,000", Srt.time(-3.0))
    }

    @Test
    fun `phu de tieng Viet dung cau truc SRT`() {
        val segs = listOf(
            Segment(0, 1.0, 2.5, "Hello", "en", "Xin chào"),
            Segment(1, 3.0, 4.0, "Bye", "en", ""),
        )
        val expected = "1\n00:00:01,000 --> 00:00:02,500\nXin chào\n\n" +
            "2\n00:00:03,000 --> 00:00:04,000\nBye\n\n"
        assertEquals(expected, Srt.vietnamese(segs))
    }

    @Test
    fun `doc ma ngon ngu cua SenseVoice`() {
        assertEquals("en", Pipeline.parseLang("<|en|>"))
        assertEquals("ja", Pipeline.parseLang("<|ja|>"))
        assertEquals("zh", Pipeline.parseLang("zh"))
    }
}
