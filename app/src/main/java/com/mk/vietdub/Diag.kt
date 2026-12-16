package com.mk.vietdub

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Chẩn đoán lỗi: ghi lại từng bước đang chạy (ghi xuống bộ nhớ ngay lập tức) và
 * lỗi văng app, để lần mở app sau hiện ra cho người dùng sao chép gửi lại.
 */
object Diag {
    private lateinit var dir: File
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    fun init(app: Application) {
        dir = File(app.filesDir, "diag").apply { mkdirs() }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                writeSync(
                    File(dir, "crash.txt"),
                    "Thời điểm: ${Date()}\nLuồng: ${thread.name}\n" +
                        "Bước cuối: ${readStep()}\n\n$sw",
                )
            }
            previous?.uncaughtException(thread, e)
        }
    }

    /** Ghi lại bước sắp chạy. Nếu app văng, bước này sẽ được báo ở lần mở sau. */
    fun step(text: String) {
        val line = "${fmt.format(Date())}  $text"
        _log.update { (it + line).takeLast(60) }
        runCatching { writeSync(File(dir, "step.txt"), line) }
    }

    private fun readStep(): String =
        runCatching { File(dir, "step.txt").readText() }.getOrDefault("(không rõ)")

    private fun writeSync(f: File, text: String) {
        FileOutputStream(f).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
    }

    /**
     * Gom báo lỗi của các lần app bị tắt bất thường kể từ lần xem trước.
     * Trả về null nếu không có gì mới.
     */
    fun pendingReport(ctx: Context): String? {
        val prefs = ctx.getSharedPreferences("diag", Context.MODE_PRIVATE)
        val seen = prefs.getLong("seen_exit", 0L)
        val sb = StringBuilder()
        var newest = seen

        val crashFile = File(dir, "crash.txt")
        if (crashFile.exists()) {
            sb.append("== Lỗi Java ==\n").append(crashFile.readText().take(6000)).append("\n\n")
        }

        if (Build.VERSION.SDK_INT >= 30) {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val exits = runCatching {
                am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5)
            }.getOrDefault(emptyList())
            for (e in exits) {
                if (e.timestamp <= seen) continue
                newest = maxOf(newest, e.timestamp)
                if (e.reason == ApplicationExitInfo.REASON_USER_REQUESTED ||
                    e.reason == ApplicationExitInfo.REASON_EXIT_SELF
                ) continue
                sb.append("== App bị tắt: ${reasonName(e.reason)} ==\n")
                sb.append("Lúc: ${Date(e.timestamp)}\n")
                sb.append("Tiến trình: ${e.processName}, status=${e.status}, importance=${e.importance}\n")
                sb.append("RAM: pss=${e.pss / 1024} MB, rss=${e.rss / 1024} MB\n")
                e.description?.let { sb.append("Mô tả: $it\n") }
                if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                    e.reason == ApplicationExitInfo.REASON_ANR
                ) {
                    val trace = runCatching {
                        e.traceInputStream?.use { s -> printableStrings(s.readBytes()) }
                    }.getOrNull()
                    if (!trace.isNullOrBlank()) sb.append("Dấu vết:\n").append(trace).append('\n')
                }
                sb.append('\n')
            }
        }

        if (sb.isEmpty()) {
            prefs.edit().putLong("seen_exit", newest).apply()
            return null
        }
        sb.insert(0, "Bước cuối trước khi tắt: ${readStep()}\n" +
            "Máy: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n" +
            "App: ${appVersion(ctx)}\n\n")
        return sb.toString()
    }

    /** Đánh dấu đã xem báo lỗi để lần sau không hiện lại. */
    fun clearReport(ctx: Context) {
        File(dir, "crash.txt").delete()
        val prefs = ctx.getSharedPreferences("diag", Context.MODE_PRIVATE)
        var newest = prefs.getLong("seen_exit", 0L)
        if (Build.VERSION.SDK_INT >= 30) {
            val am = ctx.getSystemService(ActivityManager::class.java)
            runCatching { am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5) }
                .getOrDefault(emptyList())
                .forEach { newest = maxOf(newest, it.timestamp) }
        }
        prefs.edit().putLong("seen_exit", newest).apply()
    }

    private fun appVersion(ctx: Context): String = runCatching {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        "${pi.versionName}"
    }.getOrDefault("?")

    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "lỗi Java (CRASH)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "lỗi native (CRASH_NATIVE)"
        ApplicationExitInfo.REASON_ANR -> "treo (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "thiếu RAM (LOW_MEMORY)"
        ApplicationExitInfo.REASON_SIGNALED -> "bị hệ thống tắt (SIGNALED)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "dùng quá nhiều tài nguyên"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "khởi động lỗi"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "đổi quyền"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "phụ thuộc bị tắt"
        ApplicationExitInfo.REASON_OTHER -> "khác (OTHER)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "người dùng buộc dừng"
        else -> "mã $r"
    }

    /** Lấy các đoạn chữ đọc được trong file tombstone (tên thư viện, hàm, tín hiệu lỗi). */
    private fun printableStrings(bytes: ByteArray): String {
        val out = LinkedHashSet<String>()
        val cur = StringBuilder()
        fun flush() {
            if (cur.length >= 5) out.add(cur.toString())
            cur.setLength(0)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) cur.append(c.toChar()) else flush()
            if (out.size >= 120) break
        }
        flush()
        return out.joinToString("\n").take(8000)
    }
}

class MkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
    }
}
