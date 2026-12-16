package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFitTest {

    @Test
    fun `cau dau bat dau dung luc cau goc`() {
        assertEquals(12.0, VoiceFit.startFor(12.0, previousEnd = -1.0), 1e-9)
    }

    @Test
    fun `cau truoc chua doc xong thi doc noi ngay sau`() {
        assertEquals(10.55, VoiceFit.startFor(10.0, previousEnd = 10.5), 1e-9)
    }

    @Test
    fun `khoang trong tinh toi cau ke tiep hoac het video`() {
        assertEquals(3.0, VoiceFit.availableFor(2.0, nextStart = 5.0, videoEnd = 100.0), 1e-9)
        assertEquals(1.0, VoiceFit.availableFor(99.0, nextStart = null, videoEnd = 100.0), 1e-9)
        // Câu kế tiếp đã qua: vẫn chừa tối thiểu 0,2 giây.
        assertEquals(0.2, VoiceFit.availableFor(6.0, nextStart = 5.0, videoEnd = 100.0), 1e-9)
    }

    @Test
    fun `doc nhanh hon khi cau dai nhung khong qua 1_5 lan`() {
        assertEquals(1f, VoiceFit.speedFor(2.0, 3.0), 0f)
        val s = VoiceFit.speedFor(3.3, 3.0)
        assertTrue(s > 1.1f && s < 1.2f)
        assertEquals(VoiceFit.MAX_SPEED, VoiceFit.speedFor(10.0, 2.0), 0f)
    }

    @Test
    fun `cat khoang lang dau cuoi`() {
        val rate = 1000
        val samples = FloatArray(1000)
        for (i in 300 until 600) samples[i] = 0.5f
        val out = VoiceFit.trimSilence(samples, rate, padSec = 0.01)
        assertEquals(300 + 2 * 10, out.size)
        assertTrue(VoiceFit.trimSilence(FloatArray(100), rate).isEmpty())
    }

    @Test
    fun `tron am thanh khong bi tran`() {
        assertEquals(32767.toShort(), VoiceFit.mix(30000, 1f, 1f))
        assertEquals((-32768).toShort(), VoiceFit.mix(-30000, -1f, 1f))
        assertEquals(3000.toShort(), VoiceFit.mix(10000, 0f, 0.3f))
    }

    @Test
    fun `noi cac doan giong doc co khoang nghi`() {
        val out = VoiceFit.join(listOf(floatArrayOf(1f, 1f), floatArrayOf(2f)), sampleRate = 100, gapSec = 0.03)
        assertEquals(listOf(1f, 1f, 0f, 0f, 0f, 2f), out.toList())
        assertEquals(0, VoiceFit.join(emptyList(), 100).size)
    }

    @Test
    fun `doi tan so mau`() {
        val same = floatArrayOf(0f, 1f)
        assertTrue(VoiceFit.resample(same, 22050, 22050) === same)
        val up = VoiceFit.resample(floatArrayOf(0f, 1f, 0f, -1f), 8000, 16000)
        assertEquals(8, up.size)
        assertEquals(0.5f, up[1], 1e-6f)
        assertEquals(2, VoiceFit.resample(floatArrayOf(0f, 1f, 0f, -1f), 16000, 8000).size)
    }
}
