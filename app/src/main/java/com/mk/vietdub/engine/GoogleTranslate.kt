package com.mk.vietdub.engine

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Dịch sang tiếng Việt bằng Google Dịch offline (ML Kit). Mỗi gói ngôn ngữ khoảng 30 MB.
 * Các hàm ở đây chặn luồng (blocking), chỉ gọi ngoài luồng giao diện.
 */
object GoogleTranslate {

    /** Các gói cần có sẵn: tiếng Việt + 3 thứ tiếng nguồn hay dùng. */
    val REQUIRED = listOf(
        TranslateLanguage.VIETNAMESE,
        TranslateLanguage.ENGLISH,
        TranslateLanguage.JAPANESE,
        TranslateLanguage.CHINESE,
    )

    private val conditions = DownloadConditions.Builder().build()

    /** Đổi mã ngôn ngữ của SenseVoice sang mã của ML Kit. */
    fun sourceFor(lang: String): String = when (lang) {
        "ja" -> TranslateLanguage.JAPANESE
        "zh", "yue" -> TranslateLanguage.CHINESE
        "ko" -> TranslateLanguage.KOREAN
        else -> TranslateLanguage.ENGLISH
    }

    fun downloadedLanguages(): Set<String> =
        Tasks.await(
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java),
        ).map { it.language }.toSet()

    /** Tiếng Anh có sẵn trong thư viện nên không bắt buộc phải thấy trong danh sách đã tải. */
    fun missing(downloaded: Set<String>): List<String> =
        REQUIRED.filter { it != TranslateLanguage.ENGLISH && it !in downloaded }

    /** Tải các gói còn thiếu (chạy tuần tự). */
    fun downloadMissing() {
        val manager = RemoteModelManager.getInstance()
        for (lang in missing(downloadedLanguages())) {
            Tasks.await(manager.download(TranslateRemoteModel.Builder(lang).build(), conditions))
        }
    }

    /** Một phiên dịch: giữ sẵn bộ dịch cho từng thứ tiếng nguồn, đóng lại khi xong. */
    class Session : AutoCloseable {
        private val clients = HashMap<String, Translator>()

        fun translate(text: String, source: String): String {
            val client = clients.getOrPut(source) {
                Translation.getClient(
                    TranslatorOptions.Builder()
                        .setSourceLanguage(source)
                        .setTargetLanguage(TranslateLanguage.VIETNAMESE)
                        .build(),
                ).also { Tasks.await(it.downloadModelIfNeeded(conditions)) }
            }
            return Tasks.await(client.translate(text)).trim()
        }

        override fun close() {
            clients.values.forEach { it.close() }
            clients.clear()
        }
    }
}
