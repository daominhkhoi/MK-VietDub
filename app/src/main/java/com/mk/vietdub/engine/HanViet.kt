package com.mk.vietdub.engine

import java.io.BufferedReader

/**
 * Đổi tên tiếng Trung đang viết bằng pinyin trong bản dịch ("Zhang Wei")
 * sang âm Hán Việt ("Trương Vĩ"), dựa vào chữ Hán trong câu gốc (张伟).
 *
 * Bảng dữ liệu: assets/hanviet.tsv, mỗi dòng "chữ<TAB>pinyin=âm;pinyin=âm".
 */
class HanViet private constructor(
    private val readings: Map<Char, Map<String, String>>,
) {
    /** Tất cả âm pinyin (không dấu, "ü" viết là "v"). */
    private val syllables: Set<String> = readings.values.flatMapTo(HashSet()) { it.keys }
    private val maxLen = syllables.maxOfOrNull { it.length } ?: 6

    /** Các cách tách một từ thành âm pinyin ("xian" → [xian], [xi, an]). Rỗng nếu không phải pinyin. */
    fun segment(word: String): List<List<String>> {
        val w = normalize(word) ?: return emptyList()
        val parts = w.split('\'').filter { it.isNotEmpty() }
        var result = listOf(emptyList<String>())
        for (p in parts) {
            val segs = segmentPart(p)
            if (segs.isEmpty()) return emptyList()
            result = result.flatMap { a -> segs.map { a + it } }.take(MAX_WAYS)
        }
        return result
    }

    fun isPinyin(word: String): Boolean = segment(word).isNotEmpty()

    private fun segmentPart(s: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        fun go(i: Int, acc: List<String>) {
            if (out.size >= MAX_WAYS) return
            if (i == s.length) { out += acc; return }
            for (len in minOf(maxLen, s.length - i) downTo 1) {
                val syl = s.substring(i, i + len)
                if (syl in syllables) go(i + len, acc + syl)
            }
        }
        go(0, emptyList())
        return out
    }

    /**
     * Đổi một cụm từ pinyin liền nhau (["Zhang", "Wei"]) sang Hán Việt, dựa vào chữ Hán
     * trong [source]. Trả về từng từ đã đổi ("Trương", "Vĩ"); null nếu không tìm thấy
     * chữ Hán khớp liền nhau trong câu gốc.
     */
    fun convertRun(words: List<String>, source: String): List<String>? {
        val han = source.filter { it in readings }
        if (han.isEmpty()) return null
        // Thử mọi cách tách của từng từ (thường chỉ có 1 cách).
        val choices = words.map { w -> segment(w).ifEmpty { return null } }
        var combos = listOf(emptyList<List<String>>())
        for (c in choices) combos = combos.flatMap { a -> c.map { a + listOf(it) } }.take(MAX_WAYS)
        for (combo in combos) {
            val flat = combo.flatten()
            val hv = align(flat, han) ?: continue
            var k = 0
            return combo.map { syls ->
                syls.joinToString(" ") { capitalize(hv[k++]) }
            }
        }
        return null
    }

    /** Tìm đoạn chữ Hán liền nhau trong [han] đọc đúng các âm [syls]; trả về âm Hán Việt. */
    private fun align(syls: List<String>, han: String): List<String>? {
        if (syls.isEmpty() || syls.size > han.length) return null
        for (start in 0..han.length - syls.size) {
            val out = ArrayList<String>(syls.size)
            for (k in syls.indices) {
                val hv = readings[han[start + k]]?.get(syls[k]) ?: break
                out += hv
            }
            if (out.size == syls.size) return out
        }
        return null
    }

    companion object {
        private const val MAX_WAYS = 16

        fun load(reader: BufferedReader): HanViet {
            val map = HashMap<Char, Map<String, String>>(16_000)
            reader.useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val tab = line.indexOf('\t')
                    if (tab != 1) continue
                    val m = LinkedHashMap<String, String>(2)
                    for (pair in line.substring(tab + 1).split(';')) {
                        val eq = pair.indexOf('=')
                        if (eq > 0) m.putIfAbsent(pair.substring(0, eq), pair.substring(eq + 1))
                    }
                    if (m.isNotEmpty()) map[line[0]] = m
                }
            }
            return HanViet(map)
        }

        /** Chữ thường, bỏ dấu thanh pinyin; null nếu có chữ không phải pinyin. */
        fun normalize(word: String): String? {
            val sb = StringBuilder()
            for (ch in java.text.Normalizer.normalize(word.lowercase(), java.text.Normalizer.Form.NFD)) {
                when (ch) {
                    in 'a'..'z' -> sb.append(ch)
                    '\'', '’' -> sb.append('\'')
                    '̄', '́', '̌', '̀' -> Unit // dấu thanh
                    '̈' -> { // ü
                        if (sb.isNotEmpty() && sb.last() == 'u') sb.setCharAt(sb.length - 1, 'v') else return null
                    }
                    else -> return null
                }
            }
            return sb.toString().ifEmpty { null }
        }

        private fun capitalize(s: String): String =
            s.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}
