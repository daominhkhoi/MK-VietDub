package com.mk.vietdub

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal object AppUpdate {
    private const val API = "https://api.github.com/repos/daominhkhoi/MK-VietDub"
    private val tagFormat = Regex("""v(\d+\.\d+\.\d+)-b(\d+)""")
    private const val APK_TYPE = "application/vnd.android.package-archive"

    data class Release(val tag: String, val build: Long, val id: Long, val size: Long)

    private class UpdateError(message: String) : IOException(message)

    fun errorMessage(error: Exception, fallback: String): String =
        (error as? UpdateError)?.message ?: fallback

    fun latest(ctx: Context, token: String): Release? {
        val json = request("$API/releases/latest", token, "application/vnd.github+json") { connection ->
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        }
        val tag = json.getString("tag_name")
        val match = tagFormat.matchEntire(tag) ?: throw UpdateError("Bản phát hành có tên phiên bản không hợp lệ.")
        val build = match.groupValues[2].toLong()
        if (build <= installedBuild(ctx)) return null

        val name = "MK-VietDub-${tag.removePrefix("v")}.apk"
        val assets = json.getJSONArray("assets")
        for (index in 0 until assets.length()) {
            val asset = assets.getJSONObject(index)
            if (asset.optString("name") == name && asset.optString("state") == "uploaded") {
                val id = asset.getLong("id")
                val size = asset.getLong("size")
                if (id > 0 && size > 0) return Release(tag, build, id, size)
            }
        }
        throw UpdateError("Bản ${tag} chưa có APK để tải.")
    }

    @Synchronized
    fun download(ctx: Context, release: Release, token: String): File {
        val directory = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val apk = File(directory, "update-${release.build}.apk")
        val partial = File.createTempFile("partial-", ".apk", directory)
        try {
            request("$API/releases/assets/${release.id}", token, "application/octet-stream") { connection ->
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > release.size) throw UpdateError("Kích thước APK không khớp.")
                            output.write(buffer, 0, count)
                        }
                        if (total != release.size) throw UpdateError("APK tải về chưa đủ dữ liệu.")
                    }
                }
            }
            val info = ctx.packageManager.getPackageArchiveInfo(partial.path, 0)
            if (info == null || info.packageName != ctx.packageName ||
                versionCode(info) != release.build || versionCode(info) <= installedBuild(ctx)
            ) {
                throw UpdateError("APK không khớp ứng dụng hoặc phiên bản cập nhật.")
            }
            check(partial.renameTo(apk))
            return apk
        } finally {
            partial.delete()
        }
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun cleanup(ctx: Context) {
        val build = installedBuild(ctx)
        File(ctx.cacheDir, "updates").listFiles()?.forEach { file ->
            val downloadedBuild = file.name.removePrefix("update-").removeSuffix(".apk").toLongOrNull()
            if (file.extension == "apk" && downloadedBuild != null && downloadedBuild <= build) {
                file.delete()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installedBuild(ctx: Context): Long =
        versionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    @Suppress("DEPRECATION")
    private fun versionCode(info: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun <T> request(address: String, token: String, accept: String, read: (HttpURLConnection) -> T): T {
        var url = URL(address)
        repeat(5) { hop ->
            val host = url.host
            if (url.protocol != "https" || (host != "api.github.com" && !host.endsWith(".githubusercontent.com"))) {
                throw UpdateError("GitHub trả về địa chỉ tải không hợp lệ.")
            }
            val connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", accept)
                if (hop == 0) setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                when (connection.responseCode) {
                    200 -> return read(connection)
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException()
                        url = URL(url, location)
                    }
                    401, 403, 404 -> throw UpdateError("GitHub chưa cho phép truy cập hoặc repo chưa có bản phát hành. Kiểm tra token và quyền Contents: Read-only.")
                    else -> throw UpdateError("GitHub tạm thời không trả về bản cập nhật.")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw UpdateError("GitHub chuyển hướng tải quá nhiều lần.")
    }
}

class UpdateCleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) AppUpdate.cleanup(context)
    }
}
