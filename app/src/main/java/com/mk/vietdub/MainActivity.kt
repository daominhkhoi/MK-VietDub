package com.mk.vietdub

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mk.vietdub.engine.Downloader
import com.mk.vietdub.engine.GoogleTranslate
import com.mk.vietdub.engine.ModelStatus
import com.mk.vietdub.engine.Models
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        AppUpdate.cleanup(this)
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
private val Green = Color(0xFF2E7D32)

@Composable
fun MainScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences(prefsName, 0) }
    val run by AppState.run.collectAsState()
    val scope = rememberCoroutineScope()

    var modelStatus by remember { mutableStateOf(Models.poll(ctx)) }
    var googleLangs by remember { mutableStateOf<Set<String>?>(null) }
    var googleBusy by remember { mutableStateOf(false) }
    var googleChecked by remember { mutableStateOf(false) }
    var setupError by remember { mutableStateOf<String?>(null) }
    var batteryOk by remember { mutableStateOf(isIgnoringBattery(ctx)) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    var videoUri by remember { mutableStateOf(prefs.getString("video_uri", null)?.let(Uri::parse)) }
    var videoName by remember { mutableStateOf(prefs.getString("video_name", "") ?: "") }
    var linkText by remember { mutableStateOf("") }
    var pendingLabel by remember { mutableStateOf<String?>(null) }

    var language by remember { mutableStateOf(prefs.getString("lang", "") ?: "") }
    var volume by remember { mutableStateOf(prefs.getFloat("volume", 0.3f)) }
    var speed by remember { mutableStateOf(prefs.getFloat("speed", 1.0f)) }
    val threads = remember { prefs.getInt("threads", 4) }
    var showSettings by remember { mutableStateOf(false) }

    val shared by SharedLink.pending.collectAsState()

    // Dọn model dịch cũ (HY-MT, ~1,1 GB) của bản thử trước.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { Models.removeOldTranslationModel(ctx) } }
    }

    // Cập nhật trạng thái dữ liệu + đồng hồ mỗi giây.
    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            if (tick % 5 == 0 || googleBusy || googleLangs == null) {
                googleLangs = withContext(Dispatchers.IO) {
                    runCatching { GoogleTranslate.downloadedLanguages() }.getOrNull()
                } ?: googleLangs
                googleChecked = true
            }
            tick++
            modelStatus = Models.poll(ctx)
            batteryOk = isIgnoringBattery(ctx)
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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
    val filesReady = modelStatus.values.all { it is ModelStatus.Ready }
    val modelsReady = filesReady && googleMissing?.isEmpty() == true
    // Chỉ hiện "Chuẩn bị lần đầu" khi đã hỏi xong Google Dịch, tránh nháy lúc mở app.
    val needSetup = !filesReady || (googleChecked && !modelsReady)
    val settings = RunSettings(threads = threads, language = language, originalVolume = volume, readingSpeed = speed)

    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun startDownload(url: String) {
        Diag.step("Bấm tải video: $url")
        AppState.reset(url)
        askNotifications()
        PipelineService.download(ctx, url)
    }

    fun startSetup() {
        Models.resetFailed(ctx)
        Models.startMissing(ctx)
        modelStatus = Models.poll(ctx)
        googleBusy = true
        setupError = null
        scope.launch {
            val err = withContext(Dispatchers.IO) { runCatching { GoogleTranslate.downloadMissing() }.exceptionOrNull() }
            if (err != null) setupError = "Tải gói Google Dịch lỗi: ${err.message}"
            googleBusy = false
        }
    }

    // Link được chia sẻ vào app: điền sẵn và tải video.
    LaunchedEffect(shared) {
        val url = shared ?: return@LaunchedEffect
        SharedLink.pending.value = null
        linkText = url
        if (!AppState.run.value.running) startDownload(url)
    }

    LaunchedEffect(videoUri, run.stage) {
        pendingLabel = if (run.running) null else videoUri?.let { u ->
            withContext(Dispatchers.IO) { runCatching { Pipeline.pendingLabel(ctx, u) }.getOrNull() }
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "MK VietDub",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showSettings = !showSettings }) {
                Text(if (showSettings) "Đóng cài đặt" else "Cài đặt")
            }
        }

        UpdateSection(enabled = !run.running)

        // ---------- Chuẩn bị lần đầu ----------
        if (needSetup || !batteryOk) {
            Section("Chuẩn bị lần đầu") {
                if (needSetup) {
                    val (done, total) = setupBytes(modelStatus, googleMissing)
                    val busy = googleBusy || modelStatus.values.any { it is ModelStatus.Downloading || it is ModelStatus.Extracting }
                    val failed = modelStatus.values.filterIsInstance<ModelStatus.Failed>().firstOrNull()?.message ?: setupError
                    if (busy) {
                        LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text("Đang tải dữ liệu… ${mb(done)}/${mb(total)} MB", fontSize = 13.sp, color = Color.Gray)
                    } else {
                        Text("Tải dữ liệu cho app (khoảng ${mb(total)} MB, nên dùng Wi-Fi).", fontSize = 14.sp)
                        failed?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                        Button(onClick = { startSetup() }) { Text(if (failed != null) "Thử lại" else "Tải dữ liệu") }
                    }
                }
                if (!batteryOk) {
                    Text("Cho phép chạy ngầm để app không bị tắt khi tắt màn hình.", fontSize = 14.sp)
                    OutlinedButton(onClick = { requestIgnoreBattery(ctx) }) { Text("Cho phép chạy ngầm") }
                }
            }
        }

        // ---------- Cài đặt ----------
        if (showSettings) {
            Section("Cài đặt") {
                Text("Ngôn ngữ của video")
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
                Text("Âm lượng tiếng gốc: ${(volume * 100).roundToInt()}%")
                Slider(
                    value = volume,
                    onValueChange = { volume = (it * 20).roundToInt() / 20f },
                    onValueChangeFinished = { prefs.edit().putFloat("volume", volume).apply() },
                    valueRange = 0f..1f,
                    enabled = !run.running,
                )
                Text("Tốc độ đọc")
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
                Text("Phiên bản ${appVersion(ctx)}", fontSize = 12.sp, color = Color.Gray)
            }
        }

        // ---------- Thuyết minh video ----------
        Section("Thuyết minh video") {
            OutlinedTextField(
                value = linkText,
                onValueChange = { linkText = it },
                placeholder = { Text("Dán link TikTok / Facebook") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !run.running,
                trailingIcon = {
                    TextButton(enabled = !run.running, onClick = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                        Downloader.extractUrl(text)?.let { linkText = it }
                    }) { Text("Dán") }
                },
            )
            val url = Downloader.extractUrl(linkText)
            OutlinedButton(
                enabled = !run.running && url != null,
                onClick = { url?.let { startDownload(it) } },
            ) { Text("Chỉ tải") }

            HorizontalDivider(Modifier.padding(vertical = 4.dp))

            OutlinedButton(onClick = { pickVideo.launch(arrayOf("video/*")) }, enabled = !run.running) {
                Text("Chọn video trong máy")
            }
            if (videoName.isNotBlank()) {
                Text(videoName, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                pendingLabel?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sẽ làm tiếp phần đang dở", fontSize = 13.sp, color = Green, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            videoUri?.let { u -> scope.launch(Dispatchers.IO) { Pipeline.discardPending(ctx, u) } }
                            pendingLabel = null
                        }) { Text("Làm lại từ đầu") }
                    }
                }
                Button(
                    enabled = modelsReady && videoUri != null && !run.running,
                    onClick = {
                        Diag.step("Bấm Bắt đầu: $videoName")
                        AppState.reset(videoName)
                        askNotifications()
                        PipelineService.start(ctx, videoUri!!, videoName, settings)
                    },
                ) { Text("Bắt đầu thuyết minh") }
            }
        }

        // ---------- Tiến độ / kết quả ----------
        if (run.stage != Stage.IDLE) {
            Section(null) {
                when {
                    run.running -> {
                        Text(run.stage.label, fontWeight = FontWeight.Medium)
                        LinearProgressIndicator(progress = { run.progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            progressDetail(run) + " · " + clock((nowMs - run.startedAtMs) / 1000.0),
                            fontSize = 13.sp, color = Color.Gray,
                        )
                        OutlinedButton(onClick = { PipelineService.stop(ctx) }) { Text("Dừng") }
                    }
                    run.stage == Stage.DONE -> {
                        val video = run.videoUri ?: run.downloadedUri
                        Text(if (run.videoUri != null) "Xong! Video đã lưu vào Thư viện." else "Đã tải xong.", color = Green, fontWeight = FontWeight.Medium)
                        video?.let { v ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { openVideo(ctx, Uri.parse(v)) }) { Text("Xem video") }
                                OutlinedButton(onClick = { shareVideo(ctx, Uri.parse(v)) }) { Text("Chia sẻ") }
                            }
                        }
                    }
                    run.stage == Stage.CANCELLED -> Text("Đã dừng. Bấm Bắt đầu thuyết minh để làm tiếp.")
                    run.stage == Stage.ERROR -> {
                        Text(run.error ?: "Có lỗi", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

/** Dòng mô tả ngắn cho tiến độ. */
private fun progressDetail(run: RunState): String = when (run.stage) {
    Stage.DOWNLOADING -> "${(run.progress * 100).toInt()}%"
    Stage.LISTENING -> "Đã nghe ${run.segmentsFound} câu"
    Stage.TRANSLATING -> "Đã dịch ${run.translated}/${run.segmentsFound} câu"
    Stage.SPEAKING -> "Đã đọc ${run.spoken}/${run.segmentsFound} câu"
    Stage.RENDERING -> "${(run.progress * 100).toInt()}%"
    else -> run.videoName.take(40)
}

/** Tổng dung lượng dữ liệu đã tải / cần tải (byte). */
private fun setupBytes(status: Map<String, ModelStatus>, googleMissing: List<String>?): Pair<Long, Long> {
    val googleBytes = 3 * 30_000_000L
    var done = 0L
    var total = googleBytes
    for (m in Models.ALL) {
        total += m.approxBytes
        done += when (val st = status[m.key]) {
            ModelStatus.Ready, ModelStatus.Extracting -> m.approxBytes
            is ModelStatus.Downloading -> st.done.coerceAtMost(m.approxBytes)
            else -> 0L
        }
    }
    if (googleMissing != null) done += googleBytes - googleMissing.size * 30_000_000L
    return done to total
}

@Composable
private fun Section(title: String?, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            content()
        }
    }
}

private fun mb(bytes: Long) = bytes / 1_000_000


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

@Composable
private fun UpdateSection(enabled: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<AppUpdate.Release?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    Section("Cập nhật ứng dụng") {
        Text("Phiên bản hiện tại: ${appVersion(ctx)}")
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; release = null; message = "" },
            label = { Text("Token GitHub chỉ đọc") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )
        OutlinedButton(enabled = enabled && !busy && token.isNotBlank(), onClick = {
            busy = true
            release = null
            message = "Đang kiểm tra…"
            val credential = token.trim()
            scope.launch {
                try {
                    release = withContext(Dispatchers.IO) { AppUpdate.latest(ctx, credential) }
                    message = release?.let { "Có bản mới ${it.tag}" } ?: "Bạn đang dùng bản mới nhất."
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = AppUpdate.errorMessage(e, "Không kiểm tra được cập nhật.")
                } finally {
                    busy = false
                }
            }
        }) { Text("Kiểm tra cập nhật") }
        release?.let { next ->
            Button(enabled = enabled && !busy, onClick = {
                if (!ctx.packageManager.canRequestPackageInstalls()) {
                    message = "Cho phép cài ứng dụng từ nguồn này, rồi quay lại bấm Cập nhật."
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
                    }
                } else {
                    busy = true
                    message = "Đang tải APK…"
                    val credential = token.trim()
                    scope.launch {
                        try {
                            val apk = withContext(Dispatchers.IO) { AppUpdate.download(ctx, next, credential) }
                            AppUpdate.install(ctx, apk)
                            message = "Xác nhận cài đặt trong cửa sổ Android."
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = AppUpdate.errorMessage(e, "Không tải hoặc mở được APK.")
                        } finally {
                            busy = false
                        }
                    }
                }
            }) { Text("Cập nhật") }
        }
        if (message.isNotEmpty()) Text(message)
    }
}

private fun appVersion(ctx: android.content.Context): String = runCatching {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
}.getOrDefault("")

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
