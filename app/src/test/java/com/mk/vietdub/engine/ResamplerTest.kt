package com.mk.vietdub.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.sin

class ResamplerTest {

    @Test
    fun `48kHz xuong 16kHz giam con mot phan ba so mau`() {
        val r = Resampler(48000, 16000)
        val out = r.process(FloatArray(48000) { 0.5f })
        assertTrue("got ${out.size}", abs(out.size - 16000) <= 2)
    }

    @Test
    fun `tin hieu khong doi giu nguyen gia tri`() {
        val out = Resampler(44100, 16000).process(FloatArray(44100) { 0.25f })
        assertTrue(out.isNotEmpty())
        out.forEach { assertEquals(0.25f, it, 1e-5f) }
    }

    @Test
    fun `xu ly theo tung khuc cho ket qua giong xu ly mot lan`() {
        val input = FloatArray(48000 * 3) { i -> sin(2 * PI * 440 * i / 48000).toFloat() }
        val whole = Resampler(48000, 16000).process(input)

        val chunked = Resampler(48000, 16000)
        val parts = ArrayList<Float>()
        var off = 0
        val sizes = intArrayOf(1024, 777, 4096, 333, 2048)
        var k = 0
        while (off < input.size) {
            val n = minOf(sizes[k++ % sizes.size], input.size - off)
            parts.addAll(chunked.process(input.copyOfRange(off, off + n)).toList())
            off += n
        }
        assertEquals(whole.size, parts.size)
        assertArrayEquals(whole, parts.toFloatArray(), 1e-5f)
    }

    @Test
    fun `cung tan so thi tra ve nguyen ban`() {
        val input = floatArrayOf(0.1f, 0.2f, 0.3f)
        assertArrayEquals(input, Resampler(16000, 16000).process(input), 0f)
    }
}
