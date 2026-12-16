package com.mk.vietdub.engine

/**
 * Tạo prompt cho HY-MT 1.5 theo đúng các mẫu trong trang model của Tencent,
 * và làm sạch câu trả lời.
 */
object Translator {

    /**
     * @param source câu cần dịch
     * @param lang mã ngôn ngữ nguồn (en, ja, zh, yue, ko...)
     * @param context vài câu thoại ngay trước đó (để dịch đúng ngữ cảnh), có thể null
     */
    fun buildPrompt(source: String, lang: String, context: String?): String {
        val isChinese = lang == "zh" || lang == "yue"
        return when {
            !context.isNullOrBlank() ->
                // Mẫu "dịch theo ngữ cảnh" của HY-MT.
                "$context\n参考上面的信息，把下面的文本翻译成越南语，注意不需要翻译上文，也不要额外解释：\n$source"
            isChinese ->
                "将以下文本翻译为越南语，注意只需要输出翻译后的结果，不要额外解释：\n\n$source"
            else ->
                "Translate the following segment into Vietnamese, without additional explanation.\n\n$source"
        }
    }

    /** Số token tối đa cho câu trả lời, dựa trên độ dài câu gốc. */
    fun maxTokensFor(source: String): Int = (48 + source.length * 3).coerceAtMost(256)

    fun clean(raw: String): String {
        var s = raw.trim()
        // Bỏ các tiền tố thừa nếu model lỡ thêm vào.
        val prefixes = listOf("Bản dịch:", "Dịch:", "Tiếng Việt:", "译文：", "翻译：")
        for (p in prefixes) {
            if (s.startsWith(p)) s = s.removePrefix(p).trim()
        }
        s = s.replace("\r", " ").replace("\n", " ").replace(Regex("\\s{2,}"), " ")
        if (s.length >= 2 && s.first() == '"' && s.last() == '"') {
            s = s.substring(1, s.length - 1).trim()
        }
        return s
    }
}
