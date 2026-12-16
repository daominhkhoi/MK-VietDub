package com.mk.vietdub

import com.mk.vietdub.engine.Segment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class Stage(val label: String) {
    IDLE("Chưa chạy"),
    PREPARING("Đang chuẩn bị"),
    LISTENING("Bước 1/2: Đang nghe lời thoại"),
    LOADING_MT("Đang nạp model dịch"),
    TRANSLATING("Bước 2/2: Đang dịch sang tiếng Việt"),
    SAVING("Đang lưu phụ đề"),
    DONE("Xong"),
    CANCELLED("Đã dừng"),
    ERROR("Lỗi"),
}

data class RunSettings(
    val threads: Int = 4,
    val useContext: Boolean = true,
    /** "" = tự nhận, hoặc en / ja / zh */
    val language: String = "",
)

data class Report(
    val videoSec: Double,
    val listenSec: Double,
    val asrSec: Double,
    val loadMtSec: Double,
    val translateSec: Double,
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
    val error: String? = null,
) {
    val running: Boolean
        get() = stage in setOf(
            Stage.PREPARING, Stage.LISTENING, Stage.LOADING_MT, Stage.TRANSLATING, Stage.SAVING,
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
