package com.mk.vietdub.engine

import java.text.Normalizer

/** Một đoạn của câu thuyết minh, đọc bằng giọng Việt hoặc giọng Mỹ. */
data class SpeechPart(val text: String, val english: Boolean)

/**
 * Xử lý tên riêng và từ nước ngoài còn sót lại trong bản dịch tiếng Việt.
 *
 * Giọng đọc tiếng Việt bỏ qua (không đọc) mọi từ không có trong bảng phát âm, nên:
 * - Video tiếng Anh: tên/từ tiếng Anh được đọc bằng giọng Mỹ.
 * - Video tiếng Trung: tên viết bằng pinyin được đổi sang âm Hán Việt (cả phụ đề).
 * - Video tiếng Nhật: tên romaji được đọc theo từng âm kiểu Việt ("Yamada" → "da ma đa"),
 *   phụ đề giữ nguyên.
 *
 * @param isVi từ (chữ thường) có trong bảng phát âm tiếng Việt.
 * @param isEn từ (chữ thường) có trong bảng phát âm tiếng Anh; null nếu không có giọng Mỹ.
 */
class NameReader(
    private val isVi: (String) -> Boolean,
    private val isEn: ((String) -> Boolean)?,
    private val hanViet: HanViet?,
) {
    private val romaji = Romaji(isVi)

    private class Token(var text: String, val word: Boolean)

    /** Câu dùng cho phụ đề: video tiếng Trung đổi pinyin sang Hán Việt, còn lại giữ nguyên. */
    fun subtitle(vi: String, lang: String, source: String): String {
        if (!isChinese(lang) || hanViet == null) return vi
        val tokens = tokenize(vi)
        return if (applyHanViet(tokens, source)) tokens.joinToString("") { it.text } else vi
    }

    /** Chia câu thành các đoạn để đọc. Câu toàn tiếng Việt trả về nguyên văn, một đoạn. */
    fun speech(vi: String, lang: String, source: String): List<SpeechPart> {
        val tokens = tokenize(vi)
        if (tokens.none { it.word && isForeign(it.text) }) return listOf(SpeechPart(vi, false))
        if (isChinese(lang) && hanViet != null) applyHanViet(tokens, source)

        // Chọn giọng cho từng từ.
        val english = BooleanArray(tokens.size)
        var prevEnglish = false
        for ((i, t) in tokens.withIndex()) {
            if (t.word) {
                if (!isForeign(t.text)) {
                    prevEnglish = false
                } else {
                    val low = lower(t.text)
                    val enKnown = isEn?.invoke(low) == true
                    val asJapanese = if (lang == "ja" || !enKnown) romaji.toVietnamese(t.text) else null
                    when {
                        asJapanese != null -> { t.text = asJapanese; prevEnglish = false }
                        enKnown -> prevEnglish = true
                        else -> prevEnglish = false // không đọc được: để giọng Việt (sẽ bị bỏ qua)
                    }
                }
                english[i] = prevEnglish
            } else {
                // Số đọc bằng giọng Việt (có bộ đọc số); dấu câu/khoảng trắng theo từ đứng trước.
                english[i] = prevEnglish && t.text.none { it.isDigit() }
                if (t.text.any { it.isDigit() }) prevEnglish = false
            }
        }

        val parts = ArrayList<SpeechPart>()
        val sb = StringBuilder()
        var cur = english.firstOrNull() ?: false
        for ((i, t) in tokens.withIndex()) {
            if (english[i] != cur && (t.word || t.text.any { it.isDigit() })) {
                flush(parts, sb, cur)
                cur = english[i]
            }
            sb.append(t.text)
        }
        flush(parts, sb, cur)
        return parts.ifEmpty { listOf(SpeechPart(vi, false)) }
    }

    private fun flush(parts: MutableList<SpeechPart>, sb: StringBuilder, english: Boolean) {
        val text = sb.toString().trim()
        sb.clear()
        if (text.none { it.isLetterOrDigit() }) return
        val last = parts.lastOrNull()
        if (last != null && last.english == english) {
            parts[parts.lastIndex] = SpeechPart(last.text + " " + text, english)
        } else {
            parts += SpeechPart(text, english)
        }
    }

    // ------------------------------------------------------------ tiếng Trung

    /** Đổi các cụm pinyin thành Hán Việt ngay trong [tokens]. Trả về true nếu có đổi. */
    private fun applyHanViet(tokens: List<Token>, source: String): Boolean {
        val hv = hanViet ?: return false
        if (source.isBlank()) return false
        var changed = false
        var i = 0
        while (i < tokens.size) {
            // Gom một cụm từ pinyin liền nhau (chỉ cách nhau bởi khoảng trắng hoặc gạch nối).
            val run = ArrayList<Int>()
            var j = i
            while (j < tokens.size) {
                val t = tokens[j]
                if (t.word) {
                    if (isPinyinCandidate(t.text, hv)) { run += j; j++; continue }
                    break
                }
                if (run.isNotEmpty() && t.text.all { it == ' ' || it == '-' }) { j++; continue }
                break
            }
            if (run.isEmpty()) { i = maxOf(j, i + 1); continue }
            if (run.any { isForeign(tokens[it].text) }) {
                if (convert(tokens, run, source, hv)) changed = true
            } else if (run.size >= 2 && run.all { tokens[it].text[0].isUpperCase() }) {
                // Tên mà từng âm trùng chữ tiếng Việt ("Li Na"): chỉ đổi khi khớp liền trong câu gốc.
                hv.convertRun(run.map { tokens[it].text }, source)?.let { out ->
                    run.forEachIndexed { k, idx -> tokens[idx].text = out[k] }
                    changed = true
                }
            }
            i = run.last() + 1
        }
        return changed
    }

    private fun isPinyinCandidate(word: String, hv: HanViet): Boolean =
        word.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == '’' } &&
            (isForeign(word) || word[0].isUpperCase()) && hv.isPinyin(word)

    private fun convert(tokens: List<Token>, run: List<Int>, source: String, hv: HanViet): Boolean {
        val foreign = run.filter { isForeign(tokens[it].text) }
        val tries = buildList {
            add(run)
            add(run.subList(run.indexOf(foreign.first()), run.indexOf(foreign.last()) + 1))
            foreign.forEach { add(listOf(it)) }
        }.distinct()
        var changed = false
        val done = HashSet<Int>()
        for (group in tries) {
            if (group.any { it in done }) continue
            val out = hv.convertRun(group.map { tokens[it].text }, source) ?: continue
            group.forEachIndexed { k, idx -> tokens[idx].text = out[k] }
            done += group
            changed = true
            if (done.containsAll(foreign)) break
        }
        return changed
    }

    // ------------------------------------------------------------ tiện ích

    /** Từ chỉ gồm chữ La-tinh không dấu tiếng Việt và không có trong bảng phát âm tiếng Việt. */
    fun isForeign(word: String): Boolean {
        if (!word.all { it in 'a'..'z' || it in 'A'..'Z' || it in MACRONS || it == '\'' || it == '’' }) return false
        if (word.none { it.isLetter() }) return false
        return !isVi(lower(word))
    }

    private fun tokenize(text: String): List<Token> =
        WORD.findAll(text).let { matches ->
            val out = ArrayList<Token>()
            var pos = 0
            for (m in matches) {
                if (m.range.first > pos) out += Token(text.substring(pos, m.range.first), false)
                out += Token(m.value, true)
                pos = m.range.last + 1
            }
            if (pos < text.length) out += Token(text.substring(pos), false)
            out
        }

    companion object {
        private val WORD = Regex("[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)*")
        private const val MACRONS = "āīūēōĀĪŪĒŌ"

        fun isChinese(lang: String) = lang == "zh" || lang == "yue"

        fun lower(word: String): String = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFC)
    }
}
