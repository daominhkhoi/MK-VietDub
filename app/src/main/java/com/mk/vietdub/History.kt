package com.mk.vietdub

import android.content.Context
import java.io.File

/** Một video đã thuyết minh xong. */
data class HistoryItem(
    val time: Long,
    val videoName: String,
    /** content:// của video thuyết minh */
    val videoUri: String,
    /** Các file đã lưu (đường dẫn hiển thị) */
    val outputs: List<String>,
    val videoSec: Double,
    val totalSec: Double,
    val segments: Int,
)

/** Danh sách video đã làm, lưu trong file nhỏ của app (mỗi dòng 1 video). */
object History {
    private const val FILE = "history.tsv"
    private const val MAX_ITEMS = 200

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    fun load(ctx: Context): List<HistoryItem> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return decode(f.readText(Charsets.UTF_8)).sortedByDescending { it.time }
    }

    @Synchronized
    fun add(ctx: Context, item: HistoryItem) {
        val items = (load(ctx) + item).sortedByDescending { it.time }.take(MAX_ITEMS)
        save(ctx, items)
    }

    @Synchronized
    fun remove(ctx: Context, time: Long) {
        save(ctx, load(ctx).filterNot { it.time == time })
    }

    private fun save(ctx: Context, items: List<HistoryItem>) {
        val tmp = File(ctx.filesDir, "$FILE.tmp")
        tmp.writeText(encode(items), Charsets.UTF_8)
        tmp.renameTo(file(ctx))
    }

    private fun esc(s: String) =
        s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("|", "\\p")

    private fun unesc(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                sb.append(
                    when (s[i + 1]) {
                        't' -> '\t'
                        'n' -> '\n'
                        'p' -> '|'
                        else -> s[i + 1]
                    },
                )
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    fun encode(items: List<HistoryItem>): String = buildString {
        for (it in items) {
            append(it.time).append('\t')
            append(esc(it.videoName)).append('\t')
            append(esc(it.videoUri)).append('\t')
            append(it.outputs.joinToString("|") { o -> esc(o) }).append('\t')
            append(it.videoSec).append('\t')
            append(it.totalSec).append('\t')
            append(it.segments).append('\n')
        }
    }

    fun decode(text: String): List<HistoryItem> {
        val out = ArrayList<HistoryItem>()
        for (line in text.split('\n')) {
            if (line.isBlank()) continue
            val p = line.split('\t')
            if (p.size < 7) continue
            runCatching {
                out.add(
                    HistoryItem(
                        time = p[0].toLong(),
                        videoName = unesc(p[1]),
                        videoUri = unesc(p[2]),
                        outputs = if (p[3].isEmpty()) emptyList() else p[3].split('|').map { unesc(it) },
                        videoSec = p[4].toDouble(),
                        totalSec = p[5].toDouble(),
                        segments = p[6].toInt(),
                    ),
                )
            }
        }
        return out
    }
}
