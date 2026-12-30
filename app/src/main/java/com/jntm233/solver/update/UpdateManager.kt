package com.jntm233.solver.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import com.jntm233.solver.SolverPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object UpdateManager {
    private const val TAG = "KcbSolver"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    // 下载可能较慢（尤其国内网络），不设总超时；读超时保持宽松
    private val downloadHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    val apiUrl: String
        get() = "https://api.github.com/repos/${SolverPrefs.GITHUB_OWNER}/${SolverPrefs.GITHUB_REPO}/releases/latest"

    val releasesUrl: String
        get() = "https://github.com/${SolverPrefs.GITHUB_OWNER}/${SolverPrefs.GITHUB_REPO}/releases"

    suspend fun check(currentVersionName: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            android.util.Log.i(TAG, "update check start current=$currentVersionName")
            val req = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "floating-solver-android")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@withContext UpdateCheckResult.Latest(currentVersionName)
                if (!resp.isSuccessful) {
                    android.util.Log.w(TAG, "update check http=${resp.code}")
                    return@withContext UpdateCheckResult.Failed("服务器返回 ${resp.code}")
                }
                val info = UpdateParser.parseLatest(resp.body?.string().orEmpty())
                    ?: return@withContext UpdateCheckResult.Failed("未找到安装包")
                if (UpdateParser.isNewer(info.versionName, currentVersionName)) {
                    android.util.Log.i(TAG, "update available v${info.versionName}")
                    UpdateCheckResult.Available(info)
                } else {
                    android.util.Log.i(TAG, "update latest current=$currentVersionName remote=${info.versionName}")
                    UpdateCheckResult.Latest(currentVersionName)
                }
            }
        } catch (e: Exception) {
            android.util.Log.w(TAG, "update check failed: ${e.message}")
            UpdateCheckResult.Failed(e.message?.take(60) ?: "网络不可用")
        }
    }

    /** 下载源（按顺序尝试）：GitHub API 资产 → ghproxy 镜像 → release 原链接。 */
    private fun downloadCandidates(info: UpdateInfo): List<Pair<String, String?>> {
        val list = ArrayList<Pair<String, String?>>()
        list.add(info.apkApiUrl to "api-asset")
        if (info.apkUrl.startsWith("https://github.com/")) {
            list.add("https://ghproxy.net/${info.apkUrl}" to "ghproxy")
        }
        list.add(info.apkUrl to "github")
        return list
    }

    /**
     * 下载到应用专属 Download 目录。多源自动回退；若 Release 资产带 sha256 摘要，逐个校验防篡改。
     * 返回下载后的 APK 文件。
     */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
            dir.mkdirs()
            runCatching {
                dir.listFiles()?.filter { it.name.startsWith("update-") && it.name.endsWith(".apk") }?.forEach { it.delete() }
            }
            val safeVersion = info.versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")
            val out = File(dir, "update-$safeVersion.apk")
            val part = File(dir, "update-$safeVersion.apk.part")
            var lastError: String? = null
            for ((url, label) in downloadCandidates(info)) {
                try {
                    if (part.exists()) part.delete()
                    onProgress(0)
                    android.util.Log.i(TAG, "update download try $label $url")
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", if (label == "api-asset") "application/octet-stream" else "application/octet-stream")
                        .header("User-Agent", "floating-solver-android")
                        .build()
                    downloadHttp.newCall(req).execute().use { resp: Response ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val body = resp.body ?: throw IllegalStateException("内容为空")
                        val total = if (body.contentLength() > 0) body.contentLength() else info.apkSize
                        val md = MessageDigest.getInstance("SHA-256")
                        var done = 0L
                        var lastPct = -1
                        body.byteStream().use { input ->
                            FileOutputStream(part).use { output ->
                                val buf = ByteArray(32 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    md.update(buf, 0, n)
                                    done += n
                                    if (total > 0) {
                                        val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                        if (pct != lastPct) {
                                            lastPct = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }
                        if (done < 1024) throw IllegalStateException("安装包不完整")
                        val actual = md.digest().joinToString("") { "%02x".format(it) }
                        if (info.apkSha256.isNotBlank() && !actual.equals(info.apkSha256, ignoreCase = true)) {
                            throw IllegalStateException("校验不一致")
                        }
                        if (out.exists()) out.delete()
                        if (!part.renameTo(out)) {
                            part.copyTo(out, overwrite = true)
                            part.delete()
                        }
                        android.util.Log.i(TAG, "update download ok via $label, bytes=$done sha256=$actual")
                        onProgress(100)
                        return@withContext out
                    }
                } catch (e: Exception) {
                    lastError = e.message ?: "下载失败"
                    android.util.Log.w(TAG, "update download failed via $label: ${e.message}")
                    if (part.exists()) part.delete()
                }
            }
            throw IllegalStateException(lastError ?: "下载失败")
        }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** 打开系统「安装未知应用」授权页（授权后返回 App 再安装）。 */
    fun openInstallPermission(context: Context): Boolean = try {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }

    /** 尝试调起系统安装器：true=已调起安装界面；false=需允许「安装未知应用」或失败。 */
    fun installApk(context: Context, file: File): Boolean {
        if (!file.exists() || file.length() < 1024) return false
        if (!canInstall(context)) return false
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
