package com.mk.vietdub

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {

    @Test
    fun `luu va doc lai danh sach video da lam`() {
        val items = listOf(
            HistoryItem(
                time = 1765900000000,
                videoName = "Video | có \\ ký tự\tlạ.mp4",
                videoUri = "content://media/external/video/media/42",
                outputs = listOf("Movies/MK-VietDub/a.mp4", "Download/MK-VietDub/a|b.srt"),
                videoSec = 600.5,
                totalSec = 812.25,
                segments = 400,
            ),
            HistoryItem(1765900001000, "b.mp4", "content://x", emptyList(), 10.0, 20.0, 3),
        )
        assertEquals(items, History.decode(History.encode(items)))
    }

    @Test
    fun `bo qua dong hong`() {
        val text = "abc\n1\tx\ty\t\t1.0\t2.0\t3\n"
        val out = History.decode(text)
        assertEquals(1, out.size)
        assertEquals("x", out[0].videoName)
    }
}
