package com.mk.vietdub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Service chạy ngầm (foreground) để xử lý video khi tắt màn hình hoặc chuyển app khác.
 * Hiện tiến độ trên thanh thông báo.
 */
class PipelineService : Service() {

    private val crashGuard = CoroutineExceptionHandler { _, e ->
        Diag.step("LỖI không bắt được: ${e.javaClass.name}: ${e.message}")
        AppState.update { it.copy(stage = Stage.ERROR, error = "${e.javaClass.simpleName}: ${e.message}") }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + crashGuard)
    private var job: Job? = null
    private var notifyJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Diag.step("Service nhận lệnh: ${intent?.action}")
        when (intent?.action) {
            ACTION_START -> start(intent)
            ACTION_STOP -> {
                if (job?.isActive == true) job?.cancel() else stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        if (job?.isActive == true) return
        val uri = intent.getParcelableExtraCompat(EXTRA_URI) ?: return
        val name = intent.getStringExtra(EXTRA_NAME) ?: "video"
        val settings = RunSettings(
            threads = intent.getIntExtra(EXTRA_THREADS, 4),
            useContext = intent.getBooleanExtra(EXTRA_CONTEXT, true),
            language = intent.getStringExtra(EXTRA_LANG) ?: "",
        )

        createChannels()
        AppState.reset(name)
        val type = when {
            Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            Build.VERSION.SDK_INT >= 29 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        Diag.step("Gọi startForeground (SDK ${Build.VERSION.SDK_INT}, type=$type)")
        try {
            // Gọi thẳng API của Android: ServiceCompat của androidx lọc bỏ các loại dịch vụ
            // mới từ Android 15 (như mediaProcessing), khiến loại thành "none" và bị từ chối.
            val notif = progressNotification(AppState.run.value)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_PROGRESS, notif, type)
            } else {
                startForeground(NOTIF_PROGRESS, notif)
            }
        } catch (e: Throwable) {
            Diag.step("startForeground LỖI: ${e.javaClass.name}: ${e.message}")
            AppState.update {
                it.copy(stage = Stage.ERROR, error = "Không chạy ngầm được: ${e.javaClass.simpleName}: ${e.message}")
            }
            stopSelf()
            return
        }
        Diag.step("startForeground OK")

        try {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MKVietDub:pipeline")
                .apply { acquire(6 * 60 * 60 * 1000L) }
        } catch (e: Throwable) {
            Diag.step("WakeLock lỗi (bỏ qua): ${e.message}")
        }

        notifyJob = scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            while (isActive) {
                val state = AppState.run.value
                if (state.running) nm.notify(NOTIF_PROGRESS, progressNotification(state))
                delay(1000)
            }
        }

        job = scope.launch {
            try {
                Pipeline(this@PipelineService, uri, name, settings).run()
            } catch (e: CancellationException) {
                Diag.step("Người dùng dừng")
                AppState.update { it.copy(stage = Stage.CANCELLED, finishedAtMs = System.currentTimeMillis()) }
            } catch (e: Throwable) {
                Diag.step("Pipeline lỗi: ${e.javaClass.name}: ${e.message}")
                AppState.update {
                    it.copy(
                        stage = Stage.ERROR,
                        error = e.message ?: e.javaClass.simpleName,
                        finishedAtMs = System.currentTimeMillis(),
                    )
                }
            } finally {
                try {
                    finish()
                } catch (e: Throwable) {
                    Diag.step("finish lỗi: ${e.javaClass.name}: ${e.message}")
                    stopSelf()
                }
            }
        }
    }

    private fun finish() {
        notifyJob?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        val state = AppState.run.value
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).notify(NOTIF_DONE, doneNotification(state))
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+: hệ thống giới hạn thời gian chạy ngầm; dừng gọn gàng.
        job?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(state: RunState): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, PipelineService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val detail = when (state.stage) {
            Stage.LISTENING -> "Đã nghe ${state.segmentsFound} câu"
            Stage.TRANSLATING -> "Đã dịch ${state.translated}/${state.segmentsFound} câu"
            else -> state.videoName
        }
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(state.stage.label)
            .setContentText(detail)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(1000, (state.progress * 1000).toInt(), state.stage == Stage.LOADING_MT || state.stage == Stage.PREPARING)
            .setContentIntent(openAppIntent())
            .addAction(0, "Dừng", stopIntent)
            .build()
    }

    private fun doneNotification(state: RunState): Notification {
        val text = when (state.stage) {
            Stage.DONE -> "Đã xong ${state.videoName}. Phụ đề nằm trong Download/MK-VietDub."
            Stage.CANCELLED -> "Đã dừng xử lý ${state.videoName}."
            Stage.ERROR -> "Lỗi: ${state.error}"
            else -> state.stage.label
        }
        return NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("MK VietDub")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Tiến độ xử lý", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Xử lý xong", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    companion object {
        const val ACTION_START = "com.mk.vietdub.START"
        const val ACTION_STOP = "com.mk.vietdub.STOP"
        const val EXTRA_URI = "uri"
        const val EXTRA_NAME = "name"
        const val EXTRA_THREADS = "threads"
        const val EXTRA_CONTEXT = "context"
        const val EXTRA_LANG = "lang"
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_DONE = "done"
        private const val NOTIF_PROGRESS = 1
        private const val NOTIF_DONE = 2

        fun start(ctx: Context, uri: Uri, name: String, settings: RunSettings) {
            val i = Intent(ctx, PipelineService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_URI, uri)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_THREADS, settings.threads)
                .putExtra(EXTRA_CONTEXT, settings.useContext)
                .putExtra(EXTRA_LANG, settings.language)
            // Gọi startService (app đang mở nên được phép); service tự chuyển sang chạy ngầm.
            // Nếu chuyển không được thì báo lỗi thay vì làm văng app.
            ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, PipelineService::class.java).setAction(ACTION_STOP))
        }
    }
}

@Suppress("DEPRECATION")
private fun Intent.getParcelableExtraCompat(key: String): Uri? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, Uri::class.java) else getParcelableExtra(key)
