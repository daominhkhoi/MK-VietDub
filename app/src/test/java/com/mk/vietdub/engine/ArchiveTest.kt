package com.mk.vietdub.engine

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class ArchiveTest {

    private fun makeArchive(entries: Map<String, String>): File {
        val f = File.createTempFile("pack", ".tar.bz2")
        TarArchiveOutputStream(BZip2CompressorOutputStream(f.outputStream())).use { tar ->
            for ((name, text) in entries) {
                val bytes = text.toByteArray()
                val e = TarArchiveEntry(name).apply { size = bytes.size.toLong() }
                tar.putArchiveEntry(e)
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return f
    }

    @Test
    fun `giai nen va bo qua thu muc espeak`() {
        val dir = Files.createTempDirectory("models").toFile()
        val pack = makeArchive(
            mapOf(
                "voice/model.onnx" to "abc",
                "voice/tokens.txt" to "t",
                "voice/espeak-ng-data/vi_dict" to "x",
            ),
        )
        Archive.extractTarBz2(pack, dir) { !it.contains("espeak-ng-data") }
        assertEquals("abc", File(dir, "voice/model.onnx").readText())
        assertEquals("t", File(dir, "voice/tokens.txt").readText())
        assertFalse(File(dir, "voice/espeak-ng-data").exists())
        dir.deleteRecursively()
        pack.delete()
    }

    @Test
    fun `chan duong dan thoat ra ngoai`() {
        val dir = Files.createTempDirectory("models").toFile()
        val pack = makeArchive(mapOf("../evil.txt" to "x"))
        var thrown = false
        try {
            Archive.extractTarBz2(pack, dir)
        } catch (e: IOException) {
            thrown = true
        }
        assertTrue(thrown)
        assertFalse(File(dir.parentFile, "evil.txt").exists())
        dir.deleteRecursively()
        pack.delete()
    }
}
