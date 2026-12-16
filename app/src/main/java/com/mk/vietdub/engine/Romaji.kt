package com.mk.vietdub.engine

import java.text.Normalizer

/**
 * Đổi tên tiếng Nhật viết bằng chữ La-tinh (romaji) sang cách đọc tiếng Việt
 * theo từng âm, ví dụ "Yamada" → "da ma đa", "Sakura" → "xa cu ra".
 *
 * Chỉ dùng cho giọng đọc; phụ đề vẫn giữ nguyên chữ romaji.
 * Mọi âm tiết trả về đều phải có trong bảng phát âm tiếng Việt [isViSyllable],
 * nếu không thì trả về null (từ không phải romaji hoặc không đọc được).
 */
class Romaji(private val isViSyllable: (String) -> Boolean) {

    private data class Mora(val onset: String, val vowel: Char)

    /** Một âm tiết đọc theo tiếng Việt, kèm nguyên âm Nhật để gộp âm dài. */
    private class Syl(var text: String, val vowel: Char)

    fun toVietnamese(word: String): String? {
        val w = normalize(word) ?: return null
        val units = parse(w) ?: return null
        val out = ArrayList<Syl>()
        for (u in units) {
            when {
                u === N -> {
                    // Âm "n" đứng riêng: ghép vào âm trước ("ken" → "kên").
                    val prev = out.lastOrNull() ?: return null
                    val joined = prev.text + "n"
                    if (isViSyllable(joined)) prev.text = joined
                }
                u === SOKUON -> Unit // phụ âm đôi ("kk", "tt"): bỏ qua
                else -> {
                    val m = u as Mora
                    val prev = out.lastOrNull()
                    if (m.onset.isEmpty() && prev != null && isLongVowel(prev.vowel, m.vowel)) continue
                    if (m.onset.isEmpty() && prev != null && m.vowel == 'i' && !prev.text.endsWith("n")) {
                        // Gộp nguyên âm đôi: "kai" → "cai", "kei" → "kê", "toi" → "tôi".
                        val merged = when (prev.vowel) {
                            'a' -> prev.text + "i"
                            'u' -> prev.text + "i"
                            'o' -> prev.text + "i"
                            else -> null
                        }
                        if (merged != null && isViSyllable(merged)) {
                            prev.text = merged
                            continue
                        }
                    }
                    val syls = spell(m) ?: return null
                    syls.forEachIndexed { i, s ->
                        out += Syl(s, if (i == syls.lastIndex) m.vowel else ' ')
                    }
                }
            }
        }
        if (out.isEmpty()) return null
        return out.joinToString(" ") { it.text }
    }

    /** "ou", "oo", "uu", "aa", "ii", "ee", "ei" là nguyên âm dài: chỉ đọc một lần. */
    private fun isLongVowel(prev: Char, cur: Char): Boolean =
        prev == cur || (prev == 'o' && cur == 'u') || (prev == 'e' && cur == 'i')

    // ------------------------------------------------------------ tách âm

    private fun parse(w: String): List<Any>? {
        val units = ArrayList<Any>()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            if (c in VOWELS) {
                units += Mora("", c)
                i++
                continue
            }
            if (c == '\'' ) { i++; continue }
            // Phụ âm đôi: "kk", "ss", "tt", "pp", "tch".
            if (c != 'n' && i + 1 < w.length && w[i + 1] == c) { units += SOKUON; i++; continue }
            if (c == 't' && w.startsWith("tch", i)) { units += SOKUON; i++; continue }
            // "n" đứng riêng (không có nguyên âm theo sau), "m" trước b/p/m.
            if (c == 'n' && (i + 1 == w.length || (w[i + 1] !in VOWELS && w[i + 1] != 'y'))) {
                units += N
                i++
                continue
            }
            if (c == 'm' && i + 1 < w.length && w[i + 1] in "bpm") { units += N; i++; continue }
            val onset = ONSETS.firstOrNull { w.startsWith(it, i) } ?: return null
            val v = w.getOrNull(i + onset.length) ?: return null
            if (v !in VOWELS || !allowed(onset, v)) return null
            units += Mora(onset, v)
            i += onset.length + 1
        }
        return units
    }

    private fun allowed(onset: String, v: Char): Boolean = when (onset) {
        "y" -> v in "auo"
        "w" -> v in "ao"
        "ts" -> v == 'u'
        else -> if (onset.length == 2 && onset[1] == 'y') v in "auo" else true
    }

    // ------------------------------------------------------------ viết theo tiếng Việt

    /** Một âm Nhật → 1 hoặc 2 âm tiết tiếng Việt (đều có trong bảng phát âm). */
    private fun spell(m: Mora): List<String>? {
        val v = m.vowel
        val vv = viVowel(v)
        val front = v == 'i' || v == 'e'
        val candidates: List<List<String>> = when (m.onset) {
            "" -> listOf(listOf(vv))
            "k" -> listOf(listOf((if (front) "k" else "c") + vv))
            "g" -> listOf(listOf((if (front) "gh" else "g") + vv))
            "s" -> listOf(listOf("x$vv"))
            "sh" -> listOf(listOf("s$vv"), listOf("x$vv"))
            "z" -> listOf(listOf("d$vv"))
            "j" -> listOf(listOf(if (v == 'i') "gi" else "gi$vv"))
            "t" -> listOf(listOf("t$vv"))
            "ts" -> listOf(listOf("chư"), listOf("tư"))
            "ch" -> listOf(listOf("ch$vv"))
            "d" -> listOf(listOf("đ$vv"))
            "n" -> listOf(listOf("n$vv"))
            "h" -> listOf(listOf(if (v == 'u') "phu" else "h$vv"))
            "f" -> listOf(listOf("ph$vv"))
            "b" -> listOf(listOf("b$vv"))
            "p" -> listOf(listOf("p$vv"), listOf("b$vv"))
            "m" -> listOf(listOf("m$vv"))
            "r" -> listOf(listOf("r$vv"))
            "l" -> listOf(listOf("l$vv"))
            "v" -> listOf(listOf("v$vv"))
            "y" -> listOf(listOf("d$vv"))
            "w" -> listOf(listOf(if (v == 'a') "oa" else "ô"))
            "ny" -> listOf(listOf("nh$vv"))
            else -> {
                // Âm ghép với "y": "kyo", "ryu", "hya"...
                val base = when (m.onset[0]) {
                    'k' -> "k"; 'g' -> "gh"; 'h' -> "h"; 'b' -> "b"; 'p' -> "p"; 'm' -> "m"; 'r' -> "r"
                    else -> return null
                }
                listOf(listOf("${base}i$vv"), listOf("${base}i", vv))
            }
        }
        return candidates.firstOrNull { c -> c.all(isViSyllable) }
    }

    private fun viVowel(v: Char): String = when (v) {
        'e' -> "ê"
        'o' -> "ô"
        else -> v.toString()
    }

    companion object {
        private const val VOWELS = "aiueo"
        private val N = Any()
        private val SOKUON = Any()

        // Dài trước ngắn sau để khớp đúng ("sh" trước "s", "ky" trước "k").
        private val ONSETS = listOf(
            "sh", "ch", "ts", "ky", "gy", "ny", "hy", "by", "py", "my", "ry",
            "k", "g", "s", "z", "j", "t", "d", "n", "h", "f", "b", "p", "m", "r", "y", "w",
            // Không có trong tiếng Nhật, dùng khi đọc thử tên nước ngoài khác ("Elon" → "ê lôn").
            "l", "v",
        )

        /** Chữ thường, bỏ dấu ngang kéo dài (ō → ou, ū → uu...). Null nếu có chữ lạ. */
        fun normalize(word: String): String? {
            val sb = StringBuilder()
            for (ch in word.lowercase()) {
                when (ch) {
                    'ā', 'â' -> sb.append("aa")
                    'ī', 'î' -> sb.append("ii")
                    'ū', 'û' -> sb.append("uu")
                    'ē', 'ê' -> sb.append("ee")
                    'ō', 'ô' -> sb.append("ou")
                    '\'', '’' -> sb.append('\'')
                    in 'a'..'z' -> sb.append(ch)
                    else -> return null
                }
            }
            val s = Normalizer.normalize(sb.toString(), Normalizer.Form.NFC)
            return s.ifEmpty { null }
        }
    }
}
