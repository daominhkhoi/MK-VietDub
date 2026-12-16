package com.mk.vietdub.engine

import java.io.File
import java.security.MessageDigest
import java.util.Properties

/**
 * Lưu tiến độ của từng video để nếu app bị tắt giữa chừng thì lần sau làm tiếp,
 * không phải nghe/dịch/đọc lại từ đầu.
 *
 * Thư mục: <filesDir>/jobs/<khóa>/ gồm
 * - meta.properties: thông tin video và bước đã xong
 * - segments.tsv: các câu thoại (mốc thời gian, lời gốc, bản dịch)
 * - voice.pcm: rãnh giọng đọc đang làm dở
 */
class JobStore(val dir: File) {
    private val metaFile = File(dir, "meta.properties")
    private val segFile = File(dir, "segments.tsv")
    val voiceFile = File(dir, "voice.pcm")

    var videoSec: Double = 0.0
    var listened = false
    var translated = false
    /** Số câu đã đọc xong (theo thứ tự), và thời điểm kết thúc của câu đọc cuối. */
    var spokenCount = 0
    var spokenPrevEnd = -1.0
    var voiceRate = 0

    init {
        dir.mkdirs()
        if (metaFile.exists()) {
            val p = Properties()
            metaFile.inputStream().use { p.load(it) }
            videoSec = p.getProperty("videoSec")?.toDoubleOrNull() ?: 0.0
            listened = p.getProperty("listened") == "true"
            translated = p.getProperty("translated") == "true"
            spokenCount = p.getProperty("spokenCount")?.toIntOrNull() ?: 0
            spokenPrevEnd = p.getProperty("spokenPrevEnd")?.toDoubleOrNull() ?: -1.0
            voiceRate = p.getProperty("voiceRate")?.toIntOrNull() ?: 0
        }
    }

    fun saveMeta() {
        val p = Properties()
        p.setProperty("videoSec", videoSec.toString())
        p.setProperty("listened", listened.toString())
        p.setProperty("translated", translated.toString())
        p.setProperty("spokenCount", spokenCount.toString())
        p.setProperty("spokenPrevEnd", spokenPrevEnd.toString())
        p.setProperty("voiceRate", voiceRate.toString())
        val tmp = File(dir, "meta.properties.tmp")
        tmp.outputStream().use { p.store(it, "MK VietDub job") }
        tmp.renameTo(metaFile)
    }

    fun saveSegments(segments: List<Segment>) {
        val tmp = File(dir, "segments.tsv.tmp")
        tmp.writeText(encode(segments), Charsets.UTF_8)
        tmp.renameTo(segFile)
    }

    fun loadSegments(): List<Segment> =
        if (segFile.exists()) decode(segFile.readText(Charsets.UTF_8)) else emptyList()

    /** Mô tả ngắn bước đã xong, để hiện cho người dùng. */
    fun progressLabel(): String? = when {
        spokenCount > 0 -> "đã đọc thuyết minh $spokenCount câu"
        translated -> "đã nghe và dịch xong"
        listened -> "đã nghe xong"
        else -> null
    }

    fun delete() {
        dir.deleteRecursively()
    }

    companion object {
        /** Khóa của video: từ địa chỉ và kích thước file (đổi video là đổi khóa). */
        fun keyFor(uri: String, sizeBytes: Long): String {
            val md = MessageDigest.getInstance("SHA-1")
            val digest = md.digest("$uri|$sizeBytes".toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }

        private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")

        private fun unesc(s: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        't' -> sb.append('\t')
                        'n' -> sb.append('\n')
                        '\\' -> sb.append('\\')
                        else -> sb.append(s[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }

        fun encode(segments: List<Segment>): String = buildString {
            for (s in segments) {
                append(s.startSec).append('\t').append(s.endSec).append('\t')
                append(esc(s.lang)).append('\t').append(esc(s.text)).append('\t').append(esc(s.vi)).append('\n')
            }
        }

        fun decode(text: String): List<Segment> {
            val out = ArrayList<Segment>()
            for (line in text.split('\n')) {
                if (line.isBlank()) continue
                val parts = line.split('\t')
                if (parts.size < 4) continue
                out.add(
                    Segment(
                        index = out.size,
                        startSec = parts[0].toDouble(),
                        endSec = parts[1].toDouble(),
                        lang = unesc(parts[2]),
                        text = unesc(parts[3]),
                        vi = if (parts.size > 4) unesc(parts[4]) else "",
                    ),
                )
            }
            return out
        }
    }
}
