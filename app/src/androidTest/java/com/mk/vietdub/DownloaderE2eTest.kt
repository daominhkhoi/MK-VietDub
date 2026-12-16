package com.mk.vietdub

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mk.vietdub.engine.Downloader
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Tải video bằng yt-dlp từ 1 máy chủ web nhỏ chạy ngay trên máy ảo (không phụ thuộc mạng ngoài),
 * rồi kiểm tra video được lưu vào Thư viện và đọc được.
 */
@RunWith(AndroidJUnit4::class)
class DownloaderE2eTest {

    private fun serve(file: File): ServerSocket {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s: Socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    // yt-dlp có thể đóng kết nối sớm (chỉ đọc thử phần đầu file): bỏ qua lỗi đó,
                    // không để luồng máy chủ làm văng tiến trình kiểm thử.
                    runCatching { handle(s, file) }
                }
            }
        }
        return server
    }

    private fun handle(s: Socket, file: File) {
        s.use { sock ->
            val reader = sock.getInputStream().bufferedReader()
            val requestLine = reader.readLine() ?: return
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }
            val out = sock.getOutputStream()
            val isHead = requestLine.startsWith("HEAD")
            val header = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: video/mp4\r\n" +
                "Content-Length: ${file.length()}\r\n" +
                "Connection: close\r\n\r\n"
            out.write(header.toByteArray())
            if (!isHead) file.inputStream().use { it.copyTo(out) }
            out.flush()
        }
    }

    @Test
    fun taiVideoQuaYtDlpVaLuuVaoThuVien() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        val input = TestSupport.sampleVideo(inst.context, app, "sample.mp4")
        val file = File(input.path!!)
        val server = serve(file)
        try {
            Downloader.init(app)
            val url = "http://127.0.0.1:${server.localPort}/mau-thu.mp4"
            var lastLine = ""
            val res = Downloader.download(app, url) { _, line -> lastLine = line }
            Log.i("MkTest", "Tải xong: ${res.displayPath} (dòng cuối: $lastLine)")
            val info = TestSupport.tracks(app, res.uri)
            assertTrue("video tải về phải có hình và tiếng", info.hasVideo && info.hasAudio)
            app.contentResolver.delete(res.uri, null, null)
        } finally {
            server.close()
        }
    }
}
