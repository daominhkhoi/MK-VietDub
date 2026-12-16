package com.mk.vietdub.engine

import java.util.Locale

/**
 * Chọn ngôn ngữ chính của video từ các câu nghe được lúc đầu (tính theo tổng thời lượng nói),
 * để khóa ngôn ngữ cho cả video thay vì nhận từng câu (câu ngắn hay bị nhận nhầm).
 */
object LanguageLock {
    /** Số câu nghe ở chế độ tự nhận trước khi chốt ngôn ngữ. */
    const val PROBE_SEGMENTS = 10

    val SUPPORTED = setOf("en", "ja", "zh", "ko", "yue")

    fun isEmptyText(text: String): Boolean = text.isBlank() || text.none { it.isLetterOrDigit() }

    /** Ngôn ngữ có tổng thời lượng nói lớn nhất (chỉ tính câu có chữ, ngôn ngữ được hỗ trợ). */
    fun choose(segments: List<Segment>): String? =
        weights(segments).maxByOrNull { it.value }?.key

    fun summary(segments: List<Segment>): String =
        weights(segments).entries.sortedByDescending { it.value }
            .joinToString(", ") { "${it.key} ${String.format(Locale.US, "%.0f", it.value)}s" }

    private fun weights(segments: List<Segment>): Map<String, Double> {
        val w = HashMap<String, Double>()
        for (s in segments) {
            if (s.lang !in SUPPORTED || isEmptyText(s.text)) continue
            w[s.lang] = (w[s.lang] ?: 0.0) + (s.endSec - s.startSec).coerceAtLeast(0.1)
        }
        return w
    }
}
