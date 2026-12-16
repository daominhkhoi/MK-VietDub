package com.mk.vietdub

import com.mk.vietdub.engine.Segment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class Stage(val label: String) {
    IDLE("Chưa chạy"),
    PREPARING("Đang chuẩn bị"),
    DOWNLOADING("Đang tải video"),
    LISTENING("Bước 1/4: Đang nghe lời thoại"),
    LOADING_MT("Đang chuẩn bị Google Dịch"),
    TRANSLATING("Bước 2/4: Đang dịch sang tiếng Việt"),
    SPEAKING("Bước 3/4: Đang đọc thuyết minh"),
    RENDERING("Bước 4/4: Đang ghép video"),
    SAVING("Đang lưu"),
    DONE("Xong"),
    CANCELLED("Đã dừng"),
    ERROR("Lỗi"),
}

data class RunSettings(
    val threads: Int = 4,
    /** Âm lượng tiếng gốc khi có thuyết minh (0..1). */
    val originalVolume: Float = 0.3f,
    /** Tốc độ đọc cơ bản (1 = bình thường). */
    val readingSpeed: Float = 1.0f,
    /** "" = tự nhận, hoặc en / ja / zh */
    val language: String = "",
)

data class Report(
    val videoSec: Double,
    val listenSec: Double,
    val asrSec: Double,
    val loadMtSec: Double,
    val translateSec: Double,
    val speakSec: Double,
    val renderSec: Double,
    val totalSec: Double,
    val segments: Int,
    val text: String,
)

data class RunState(
    val stage: Stage = Stage.IDLE,
    val progress: Float = 0f,
    val videoName: String = "",
    val videoDurationSec: Double = 0.0,
    val startedAtMs: Long = 0L,
    val finishedAtMs: Long = 0L,
    val segmentsFound: Int = 0,
    val translated: Int = 0,
    val recent: List<Segment> = emptyList(),
    val report: Report? = null,
    val outputs: List<String> = emptyList(),
    /** content:// của video thuyết minh (để mở xem), nếu có. */
    val videoUri: String? = null,
    val spoken: Int = 0,
    /** Video vừa tải về (content://), để màn hình chọn sẵn. */
    val downloadedUri: String? = null,
    val downloadLine: String = "",
    /** Nếu đang làm tiếp video dở dang: mô tả phần đã xong lần trước. */
    val resumedFrom: String? = null,
    /** Ngôn ngữ chính của video (sau khi tự nhận hoặc theo cài đặt). */
    val detectedLang: String? = null,
    val error: String? = null,
) {
    val running: Boolean
        get() = stage in setOf(
            Stage.PREPARING, Stage.DOWNLOADING, Stage.LISTENING, Stage.LOADING_MT, Stage.TRANSLATING,
            Stage.SPEAKING, Stage.RENDERING, Stage.SAVING,
        )
}

/** Trạng thái dùng chung giữa service chạy ngầm và màn hình. */
object AppState {
    private val _run = MutableStateFlow(RunState())
    val run: StateFlow<RunState> = _run

    fun update(f: (RunState) -> RunState) = _run.update(f)

    fun reset(videoName: String) {
        _run.value = RunState(
            stage = Stage.PREPARING,
            videoName = videoName,
            startedAtMs = System.currentTimeMillis(),
        )
    }
}
