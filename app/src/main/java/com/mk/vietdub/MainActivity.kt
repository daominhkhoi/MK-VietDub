package com.mk.vietdub

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mk.vietdub.engine.Downloader
import com.mk.vietdub.engine.GoogleTranslate
import com.mk.vietdub.engine.LanguageLock
import com.mk.vietdub.engine.ModelStatus
import com.mk.vietdub.engine.Models
import com.mk.vietdub.engine.Segment
import com.mk.vietdub.engine.Srt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Link được chia sẻ vào app (từ TikTok, Facebook...), chờ màn hình xử lý. */
object SharedLink {
    val pending = MutableStateFlow<String?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShare(intent)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFFC62828),
                    secondary = Color(0xFFF9A825),
                ),
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainScreen()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val url = Downloader.extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT))
            if (url != null) {
                Diag.step("Nhận link chia sẻ: $url")
                SharedLink.pending.value = url
            }
        }
    }
}

private val prefsName = "ui"

@Composable
fun MainScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences(prefsName, 0) }
    val run by AppState.run.collectAsState()

    var modelStatus by remember { mutableStateOf(Models.poll(ctx)) }
    var videoUri by remember { mutableStateOf(prefs.getString("video_uri", null)?.let(Uri::parse)) }
    var videoName by remember { mutableStateOf(prefs.getString("video_name", "") ?: "") }
    var threads by remember { mutableStateOf(prefs.getInt("threads", 4)) }
    var googleLangs by remember { mutableStateOf<Set<String>?>(null) }
    var googleBusy by remember { mutableStateOf(false) }
    var googleError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var language by remember { mutableStateOf(prefs.getString("lang", "") ?: "") }
    var batteryOk by remember { mutableStateOf(isIgnoringBattery(ctx)) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var volume by remember { mutableStateOf(prefs.getFloat("volume", 0.3f)) }
    var speed by remember { mutableStateOf(prefs.getFloat("speed", 1.0f)) }
    var history by remember { mutableStateOf(History.load(ctx)) }
    var pendingLabel by remember { mutableStateOf<String?>(null) }
    var showModels by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var crashReport by remember { mutableStateOf(Diag.pendingReport(ctx)) }
    var linkText by remember { mutableStateOf("") }
    var autoDub by remember { mutableStateOf(prefs.getBoolean("auto_dub", true)) }
    val shared by SharedLink.pending.collectAsState()
    val diagLog by Diag.log.collectAsState()

    // Dọn model dịch cũ (HY-MT, ~1,1 GB) của bản thử trước.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { Models.removeOldTranslationModel(ctx) } }
    }

    // Cập nhật trạng thái tải model + đồng hồ mỗi giây.
    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            // Hỏi gói Google Dịch thưa hơn (5 giây/lần), trừ khi đang tải.
            if (tick % 5 == 0 || googleBusy || googleLangs == null) {
                googleLangs = withContext(Dispatchers.IO) {
                    runCatching { GoogleTranslate.downloadedLanguages() }.getOrNull()
                } ?: googleLangs
            }
            tick++
            modelStatus = Models.poll(ctx)
            batteryOk = isIgnoringBattery(ctx)
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            videoUri = uri
            videoName = queryName(ctx, uri)
            prefs.edit().putString("video_uri", uri.toString()).putString("video_name", videoName).apply()
        }
    }

    val googleMissing = googleLangs?.let { GoogleTranslate.missing(it) }
    val modelsReady = modelStatus.values.all { it is ModelStatus.Ready } && googleMissing?.isEmpty() == true

    fun startDownload(url: String) {
        Diag.step("Bấm Tải video: $url")
        AppState.reset(url)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        PipelineService.download(
            ctx, url, autoDub && modelsReady,
            RunSettings(threads = threads, language = language, originalVolume = volume, readingSpeed = speed),
        )
    }

    // Link được chia sẻ vào app: điền sẵn và tự tải.
    LaunchedEffect(shared) {
        val url = shared ?: return@LaunchedEffect
        SharedLink.pending.value = null
        linkText = url
        if (!AppState.run.value.running) startDownload(url)
    }

    LaunchedEffect(videoUri) {
        pendingLabel = videoUri?.let { u ->
            withContext(Dispatchers.IO) { runCatching { Pipeline.pendingLabel(ctx, u) }.getOrNull() }
        }
    }

    // Xong một video thì cập nhật danh sách.
    LaunchedEffect(run.stage) {
        if (run.stage == Stage.DONE) history = History.load(ctx)
        if (!run.running) {
            pendingLabel = videoUri?.let { u ->
                withContext(Dispatchers.IO) { runCatching { Pipeline.pendingLabel(ctx, u) }.getOrNull() }
            }
        }
    }

    // Video vừa tải về: chọn sẵn để thuyết minh.
    LaunchedEffect(run.downloadedUri) {
        val u = run.downloadedUri ?: return@LaunchedEffect
        videoUri = Uri.parse(u)
        videoName = run.videoName
        prefs.edit().putString("video_uri", u).putString("video_name", videoName).apply()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("MK VietDub", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("Bản ${appVersion(ctx)}: thuyết minh tiếng Việt cho video, chạy ngay trên điện thoại", color = Color.Gray)

        // ---------- Báo lỗi lần trước ----------
        crashReport?.let { report ->
            Section("Lần trước app bị tắt bất thường") {
                Text(
                    "Bấm Sao chép rồi dán gửi cho Claude để tìm nguyên nhân.",
                    fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { copyText(ctx, report) }) { Text("Sao chép") }
                    OutlinedButton(onClick = {
                        Diag.clearReport(ctx)
                        crashReport = null
                    }) { Text("Ẩn đi") }
                }
                SelectionContainer {
                    Text(report.take(4000), fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }

        // ---------- 1. Model ----------
        Section("1. Tải model (khoảng 420 MB, chỉ tải 1 lần)") {
            if (modelsReady && !showModels) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Đã tải đủ model", color = Color(0xFF2E7D32), modifier = Modifier.weight(1f))
                    TextButton(onClick = { showModels = true }) { Text("Chi tiết") }
                }
                return@Section
            }
            for (m in Models.ALL) {
                val st = modelStatus[m.key] ?: ModelStatus.Missing
                Text(m.label, fontWeight = FontWeight.Medium)
                when (st) {
                    ModelStatus.Ready -> Text("Đã có", color = Color(0xFF2E7D32))
                    ModelStatus.Missing -> Text("Chưa tải", color = Color.Gray)
                    is ModelStatus.Downloading -> {
                        LinearProgressIndicator(progress = { st.fraction }, modifier = Modifier.fillMaxWidth())
                        Text("${mb(st.done)} / ${mb(st.total)} MB", fontSize = 12.sp, color = Color.Gray)
                    }
                    is ModelStatus.Failed -> Text(st.message, color = MaterialTheme.colorScheme.error)
                    ModelStatus.Extracting -> Text("Đang giải nén…", color = Color.Gray)
                }
                Spacer(Modifier.height(4.dp))
            }
            Text("Google Dịch offline (Việt, Nhật, Trung)", fontWeight = FontWeight.Medium)
            when {
                googleMissing == null -> Text("Đang kiểm tra…", color = Color.Gray)
                googleMissing.isEmpty() -> Text("Đã có", color = Color(0xFF2E7D32))
                googleBusy -> Text("Đang tải (khoảng 30 MB mỗi thứ tiếng)…", color = Color.Gray)
                else -> Text("Còn thiếu: ${googleMissing.joinToString(", ")}", color = Color.Gray)
            }
            googleError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            if (!modelsReady) {
                Text("Nên dùng Wi-Fi. Có thể thoát app, máy vẫn tải tiếp.", fontSize = 13.sp, color = Color.Gray)
                Button(
                    enabled = !googleBusy,
                    onClick = {
                        Models.resetFailed(ctx)
                        Models.startMissing(ctx)
                        modelStatus = Models.poll(ctx)
                        googleBusy = true
                        googleError = null
                        scope.launch {
                            val err = withContext(Dispatchers.IO) {
                                runCatching { GoogleTranslate.downloadMissing() }.exceptionOrNull()
                            }
                            googleError = err?.let { "Tải gói Google Dịch lỗi: ${it.message}" }
                            googleBusy = false
                        }
                    },
                ) { Text("Tải model") }
            }
        }

        // ---------- 2. Chạy ngầm ----------
        Section("2. Cho phép chạy ngầm") {
            if (batteryOk) {
                Text("Đã cho phép chạy ngầm không giới hạn", color = Color(0xFF2E7D32))
            } else {
                Text(
                    "Để app không bị tắt khi tắt màn hình, hãy cho phép chạy ngầm. Trên máy Xiaomi/Poco, " +
                        "nên vào thêm Cài đặt > Ứng dụng > MK VietDub > Tiết kiệm pin > Không hạn chế.",
                    fontSize = 13.sp,
                )
                OutlinedButton(onClick = { requestIgnoreBattery(ctx) }) { Text("Cho phép chạy ngầm") }
            }
        }

        // ---------- 3. Cài đặt ----------
        Section("3. Cài đặt") {
            Text("Ngôn ngữ trong video")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((code, label) in listOf("" to "Tự nhận", "en" to "Anh", "ja" to "Nhật", "zh" to "Trung")) {
                    FilterChip(
                        selected = language == code,
                        onClick = { language = code; prefs.edit().putString("lang", code).apply() },
                        label = { Text(label) },
                        enabled = !run.running,
                    )
                }
            }
            Text(
                "Tự nhận: app nghe ${LanguageLock.PROBE_SEGMENTS} câu đầu để biết ngôn ngữ chính rồi dùng cho cả video. " +
                    "Biết trước ngôn ngữ thì chọn luôn sẽ chính xác hơn.",
                fontSize = 12.sp, color = Color.Gray,
            )
            Text("Âm lượng tiếng gốc khi thuyết minh: ${(volume * 100).roundToInt()}%")
            Slider(
                value = volume,
                onValueChange = { volume = (it * 20).roundToInt() / 20f },
                onValueChangeFinished = { prefs.edit().putFloat("volume", volume).apply() },
                valueRange = 0f..1f,
                enabled = !run.running,
            )
            Text("Tốc độ đọc thuyết minh")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((v, label) in listOf(0.9f to "Chậm", 1.0f to "Vừa", 1.15f to "Nhanh", 1.3f to "Rất nhanh")) {
                    FilterChip(
                        selected = abs(speed - v) < 0.01f,
                        onClick = { speed = v; prefs.edit().putFloat("speed", v).apply() },
                        label = { Text(label) },
                        enabled = !run.running,
                    )
                }
            }
            Text("Số luồng CPU (nhiều hơn thường nhanh hơn, nhưng máy nóng hơn)")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (n in listOf(2, 4, 6, 8)) {
                    FilterChip(
                        selected = threads == n,
                        onClick = { threads = n; prefs.edit().putInt("threads", n).apply() },
                        label = { Text("$n") },
                        enabled = !run.running,
                    )
                }
            }
        }

        // ---------- Tải video từ link ----------
        Section("4. Tải video Facebook / TikTok") {
            Text(
                "Dán link, hoặc trong app TikTok/Facebook bấm Chia sẻ → chọn MK VietDub.",
                fontSize = 13.sp, color = Color.Gray,
            )
            OutlinedTextField(
                value = linkText,
                onValueChange = { linkText = it },
                label = { Text("Link video") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !run.running,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = autoDub,
                    onCheckedChange = { autoDub = it; prefs.edit().putBoolean("auto_dub", it).apply() },
                    enabled = !run.running,
                )
                Text("Tải xong thì thuyết minh luôn", fontSize = 14.sp)
            }
            if (autoDub && !modelsReady) {
                Text("Chưa tải xong model nên chỉ tải video, chưa thuyết minh.", fontSize = 12.sp, color = Color.Gray)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !run.running,
                    onClick = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                        Downloader.extractUrl(text)?.let { linkText = it }
                    },
                ) { Text("Dán link") }
                Button(
                    enabled = !run.running && Downloader.extractUrl(linkText) != null,
                    onClick = { Downloader.extractUrl(linkText)?.let { startDownload(it) } },
                ) { Text("Tải về") }
            }
            if (run.stage == Stage.DOWNLOADING && run.downloadLine.isNotBlank()) {
                Text(run.downloadLine, fontSize = 11.sp, color = Color.Gray)
            }
        }

        // ---------- 5. Video ----------
        Section("5. Thuyết minh video có sẵn trong máy") {
            OutlinedButton(onClick = { pickVideo.launch(arrayOf("video/*", "audio/*")) }, enabled = !run.running) {
                Text("Chọn video")
            }
            Text(if (videoName.isBlank()) "Chưa chọn video" else videoName, fontSize = 13.sp)
            if (!run.running) {
                pendingLabel?.let { label ->
                    Text(
                        "Video này đã làm dở ($label). Bấm Bắt đầu để làm tiếp.",
                        fontSize = 13.sp, color = Color(0xFF2E7D32),
                    )
                    TextButton(onClick = {
                        videoUri?.let { u -> scope.launch(Dispatchers.IO) { Pipeline.discardPending(ctx, u) } }
                        pendingLabel = null
                    }) { Text("Làm lại từ đầu") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = modelsReady && videoUri != null && !run.running,
                    onClick = {
                        Diag.step("Bấm Bắt đầu: $videoName")
                        AppState.reset(videoName)
                        if (Build.VERSION.SDK_INT >= 33) {
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        PipelineService.start(
                            ctx, videoUri!!, videoName,
                            RunSettings(
                                threads = threads, language = language,
                                originalVolume = volume, readingSpeed = speed,
                            ),
                        )
                    },
                ) { Text("Bắt đầu") }
                if (run.running) {
                    OutlinedButton(onClick = { PipelineService.stop(ctx) }) { Text("Dừng") }
                }
            }
            if (!modelsReady) Text("Cần tải xong model trước.", fontSize = 12.sp, color = Color.Gray)
        }

        // ---------- Tiến độ ----------
        if (run.stage != Stage.IDLE) {
            Section("Tiến độ: ${run.stage.label}") {
                if (run.running) {
                    LinearProgressIndicator(progress = { run.progress }, modifier = Modifier.fillMaxWidth())
                }
                val endMs = if (run.finishedAtMs > 0) run.finishedAtMs else nowMs
                Text("Thời gian đã chạy: ${clock((endMs - run.startedAtMs) / 1000.0)}")
                run.resumedFrom?.let { Text("Làm tiếp từ lần trước ($it)", fontSize = 13.sp, color = Color(0xFF2E7D32)) }
                run.detectedLang?.let { Text("Ngôn ngữ chính của video: ${langName(it)}", fontSize = 13.sp) }
                Text("Số câu nghe được: ${run.segmentsFound}" +
                    (if (run.translated > 0) " · đã dịch: ${run.translated}" else "") +
                    (if (run.spoken > 0) " · đã đọc: ${run.spoken}" else ""))
                run.error?.let {
                    Text("Lỗi: $it", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { copyText(ctx, "Lỗi: $it\n\n" + diagLog.joinToString("\n")) }) {
                        Text("Sao chép lỗi + nhật ký")
                    }
                }
                if (run.recent.isNotEmpty()) {
                    HorizontalDivider()
                    for (s in run.recent) SegmentRow(s)
                }
            }
        }

        // ---------- Danh sách video đã làm ----------
        if (history.isNotEmpty()) {
            Section("Video đã thuyết minh (${history.size})") {
                for (h in history.take(30)) {
                    HorizontalDivider()
                    Text(h.videoName, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text(
                        "${dateText(h.time)} · video ${clock(h.videoSec)} · ${h.segments} câu · xử lý ${clock(h.totalSec)}",
                        fontSize = 12.sp, color = Color.Gray,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { openVideo(ctx, Uri.parse(h.videoUri)) }) { Text("Xem") }
                        OutlinedButton(onClick = { shareVideo(ctx, Uri.parse(h.videoUri)) }) { Text("Chia sẻ") }
                        TextButton(onClick = {
                            History.remove(ctx, h.time)
                            history = History.load(ctx)
                        }) { Text("Bỏ khỏi danh sách") }
                    }
                }
            }
        }

        // ---------- Nhật ký ----------
        if (diagLog.isNotEmpty()) {
            Section("Nhật ký các bước") {
                if (showLog || run.stage == Stage.ERROR) {
                    SelectionContainer {
                        Text(diagLog.takeLast(20).joinToString("\n"), fontSize = 11.sp, lineHeight = 14.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { copyText(ctx, diagLog.joinToString("\n")) }) { Text("Sao chép") }
                        TextButton(onClick = { showLog = false }) { Text("Ẩn") }
                    }
                } else {
                    TextButton(onClick = { showLog = true }) { Text("Xem nhật ký (dùng khi báo lỗi)") }
                }
            }
        }

        // ---------- Kết quả ----------
        run.report?.let { r ->
            Section("Kết quả") {
                Text("Video dài ${clock(r.videoSec)} · ${r.segments} câu")
                Text("Nghe lời thoại: ${clock(r.listenSec)}")
                Text("Chuẩn bị bộ dịch: ${clock(r.loadMtSec)}")
                Text("Dịch: ${clock(r.translateSec)} (${fmt(r.translateSec / r.segments)} giây/câu)")
                Text("Đọc thuyết minh: ${clock(r.speakSec)}")
                Text("Ghép video: ${clock(r.renderSec)}")
                Text("Tổng: ${clock(r.totalSec)}", fontWeight = FontWeight.Bold)
                if (r.videoSec > 0) {
                    val est = r.totalSec / r.videoSec * 100.0
                    Text("Ước tính video 1h40: khoảng ${est.toInt()} phút")
                }
                run.videoUri?.let { v ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { openVideo(ctx, Uri.parse(v)) }) { Text("Xem video") }
                        OutlinedButton(onClick = { shareVideo(ctx, Uri.parse(v)) }) { Text("Chia sẻ") }
                    }
                }
                HorizontalDivider()
                Text("File đã lưu:", fontWeight = FontWeight.Medium)
                for (p in run.outputs) Text(p, fontSize = 13.sp)
                Text(
                    "Video thuyết minh nằm trong Thư viện (thư mục Movies/MK-VietDub). " +
                        "Phụ đề nằm trong Download/MK-VietDub.",
                    fontSize = 12.sp, color = Color.Gray,
                )
            }
        }
        Section("Hướng dẫn nhanh") {
            Text(
                "• Lần đầu: bấm Tải model ở mục 1 (nên dùng Wi-Fi) và cho phép chạy ngầm ở mục 2.\n" +
                    "• Tải từ TikTok/Facebook: bấm Chia sẻ trong app đó → chọn MK VietDub, hoặc dán link ở mục 4.\n" +
                    "• Video có sẵn: chọn ở mục 5 rồi bấm Bắt đầu.\n" +
                    "• Có thể tắt màn hình, app vẫn chạy và báo tiến độ trên thanh thông báo. " +
                    "Nếu bị ngắt, mở lại và bấm Bắt đầu để làm tiếp.\n" +
                    "• Kết quả: video trong Thư viện (Movies/MK-VietDub), phụ đề trong Download/MK-VietDub.\n" +
                    "• Facebook chỉ tải được video công khai.",
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
private fun SegmentRow(s: Segment) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row {
            Text(Srt.time(s.startSec).substringBefore(','), fontSize = 11.sp, color = Color.Gray)
            Spacer(Modifier.width(6.dp))
            Text(s.lang, fontSize = 11.sp, color = Color.Gray)
        }
        Text(s.text, fontSize = 13.sp)
        if (s.vi.isNotBlank()) Text(s.vi, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFF1565C0))
    }
}

private fun mb(bytes: Long) = bytes / 1_000_000

private fun langName(code: String) = when (code) {
    "en" -> "tiếng Anh"
    "ja" -> "tiếng Nhật"
    "zh" -> "tiếng Trung"
    "ko" -> "tiếng Hàn"
    "yue" -> "tiếng Quảng Đông"
    else -> code
}

private fun dateText(ms: Long): String = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(ms))

private fun openVideo(ctx: android.content.Context, uri: Uri) {
    val i = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "video/mp4")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(i) }
}

private fun shareVideo(ctx: android.content.Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching {
        ctx.startActivity(Intent.createChooser(send, "Chia sẻ video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun copyText(ctx: android.content.Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("MK VietDub", text))
}

private fun appVersion(ctx: android.content.Context): String = runCatching {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
}.getOrDefault("")

private fun fmt(x: Double) = String.format(Locale.US, "%.1f", x)

private fun clock(sec: Double): String {
    val s = sec.toLong().coerceAtLeast(0)
    val h = s / 3600
    val m = (s / 60) % 60
    val ss = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, ss)
    else String.format(Locale.US, "%d:%02d", m, ss)
}

private fun queryName(ctx: android.content.Context, uri: Uri): String {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: "video"
    }
    return uri.lastPathSegment ?: "video"
}

private fun isIgnoringBattery(ctx: android.content.Context): Boolean =
    ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

@SuppressLint("BatteryLife")
private fun requestIgnoreBattery(ctx: android.content.Context) {
    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        .setData(Uri.parse("package:${ctx.packageName}"))
    runCatching { ctx.startActivity(i) }.onFailure {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}
