package com.mk.vietdub.engine

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException

object Archive {
    /**
     * Giải nén file .tar.bz2 vào [destDir]. [accept] quyết định file nào được giải nén
     * (dựa trên tên trong file nén). Chặn đường dẫn thoát ra ngoài thư mục đích.
     */
    fun extractTarBz2(archive: File, destDir: File, accept: (String) -> Boolean = { true }) {
        val root = destDir.canonicalFile
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive), 1 shl 16)),
        ).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val name = entry.name
                if (!accept(name)) continue
                val out = File(root, name).canonicalFile
                if (!out.path.startsWith(root.path + File.separator)) {
                    throw IOException("Đường dẫn không hợp lệ trong file nén: $name")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                    continue
                }
                if (!entry.isFile) continue
                out.parentFile?.mkdirs()
                val tmp = File(out.path + ".part")
                tmp.outputStream().use { tar.copyTo(it, 1 shl 16) }
                if (!tmp.renameTo(out)) {
                    out.delete()
                    if (!tmp.renameTo(out)) throw IOException("Không ghi được $name")
                }
            }
        }
    }
}
