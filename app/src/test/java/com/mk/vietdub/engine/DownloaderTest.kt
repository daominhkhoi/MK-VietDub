package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloaderTest {

    @Test
    fun `lay link tu doan chu chia se cua TikTok`() {
        val text = "Xem video này nhé! https://vt.tiktok.com/ZSabc123/ #fyp"
        assertEquals("https://vt.tiktok.com/ZSabc123/", Downloader.extractUrl(text))
    }

    @Test
    fun `lay link Facebook va bo dau cham cuoi cau`() {
        assertEquals(
            "https://www.facebook.com/share/v/1AbCd/",
            Downloader.extractUrl("Link: https://www.facebook.com/share/v/1AbCd/."),
        )
    }

    @Test
    fun `khong co link thi tra ve null`() {
        assertNull(Downloader.extractUrl("không có link"))
        assertNull(Downloader.extractUrl(null))
    }
}
