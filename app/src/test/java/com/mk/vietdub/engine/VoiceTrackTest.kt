package com.mk.vietdub.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VoiceTrackTest {

    @Test
    fun `ghi giong doc dung vi tri va doc lai duoc`() {
        val f = File.createTempFile("voice", ".pcm")
        try {
            val rate = 1000
            VoiceTrack(f, rate, durationSec = 10.0).use { t ->
                assertEquals(10001L, t.totalSamples)
                t.write(2.0, FloatArray(500) { 0.5f })
                // Ghi lố cuối video thì bị cắt.
                assertEquals(0.5, t.write(9.5, FloatArray(2000) { -0.25f }), 0.002)
            }
            VoiceReader(f, rate, VoiceTrack.samplesFor(10.0, rate)).use { r ->
                assertEquals(0f, r.at(1.0), 1e-4f)
                assertEquals(0.5f, r.at(2.2), 1e-3f)
                assertEquals(0f, r.at(3.0), 1e-4f)
                assertEquals(-0.25f, r.at(9.8), 1e-3f)
                assertEquals(0f, r.at(50.0), 0f)
                // Nội suy giữa 2 mẫu.
                assertEquals(0.25f, r.at(1.9995), 0.01f)
            }
        } finally {
            f.delete()
        }
    }
}
