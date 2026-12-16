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

    @Test
    fun `loi can dang nhap duoc giai thich de hieu`() {
        val msg = Downloader.friendlyError("ERROR: [facebook] 123: This video is only available for registered users. Use --cookies")
        assertEquals("Video này cần đăng nhập hoặc không công khai, app chỉ tải được video công khai.", msg)
    }

    @Test
    fun `loi khac giu dong ERROR`() {
        val msg = Downloader.friendlyError("WARNING: x\nERROR: [tiktok] abc: something broke")
        assertEquals("Tải video lỗi: ERROR: [tiktok] abc: something broke", msg)
    }
}
