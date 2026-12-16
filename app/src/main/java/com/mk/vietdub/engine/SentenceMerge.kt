package com.mk.vietdub.engine

/**
 * Bộ tách giọng nói (VAD) hay cắt 1 câu thành nhiều đoạn khi người nói ngập ngừng.
 * Dịch từng mảnh rời rạc sẽ sai nghĩa, nên ghép các đoạn liền nhau lại thành câu trọn vẹn
 * trước khi dịch: đoạn trước chưa có dấu kết câu, khoảng nghỉ ngắn, cùng thứ tiếng.
 */
object SentenceMerge {
    private val END_PUNCT = setOf('.', '?', '!', '。', '？', '！', '…', '♪')

    fun endsSentence(text: String): Boolean {
        val t = text.trimEnd('"', '\'', '”', '’', ')', '」', '』', ' ')
        return t.isNotEmpty() && t.last() in END_PUNCT
    }

    fun merge(segments: List<Segment>, maxGapSec: Double = 0.8, maxDurationSec: Double = 15.0): List<Segment> {
        val out = ArrayList<Segment>()
        for (s in segments) {
            val prev = out.lastOrNull()
            val canMerge = prev != null &&
                !endsSentence(prev.text) &&
                prev.lang == s.lang &&
                s.startSec - prev.endSec <= maxGapSec &&
                s.endSec - prev.startSec <= maxDurationSec
            if (canMerge) {
                val sep = if (s.lang == "zh" || s.lang == "ja" || s.lang == "yue") "" else " "
                out[out.size - 1] = prev!!.copy(
                    endSec = s.endSec,
                    text = prev.text.trimEnd() + sep + s.text.trimStart(),
                )
            } else {
                out.add(s.copy(index = out.size))
            }
        }
        return out
    }
}
