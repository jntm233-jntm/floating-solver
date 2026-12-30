package com.jntm233.solver.update

import org.json.JSONObject

data class UpdateAsset(val name: String, val url: String, val apiUrl: String, val size: Long, val digest: String)

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val notes: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkApiUrl: String,
    val apkSha256: String,
    val apkName: String,
    val apkSize: Long
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data class Latest(val currentVersion: String) : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

/** GitHub Release JSON 解析与版本比较（纯函数，便于单测）。 */
object UpdateParser {
    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')

    /** "1.2.3" → [1, 2, 3]；非法返回 null。 */
    fun semver(raw: String): List<Int>? {
        val parts = normalizeVersion(raw).split('.').map { it.toIntOrNull() ?: return null }
        if (parts.isEmpty() || parts.any { it < 0 }) return null
        return parts
    }

    fun isNewer(remote: String, current: String): Boolean {
        val a = semver(remote) ?: return false
        val b = semver(current) ?: return false
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun parseLatest(json: String): UpdateInfo? {
        val root = JSONObject(json)
        val tag = root.optString("tag_name").trim()
        val assetsJson = root.optJSONArray("assets") ?: return null
        val assets = ArrayList<UpdateAsset>()
        for (i in 0 until assetsJson.length()) {
            val a = assetsJson.optJSONObject(i) ?: continue
            val name = a.optString("name")
            val url = a.optString("browser_download_url")
            if (name.isNotBlank() && url.isNotBlank()) {
                assets.add(UpdateAsset(name, url, a.optString("url"), a.optLong("size", 0), a.optString("digest")))
            }
        }
        // 仅选 release APK：名字以 .apk 结尾，排除 debug / 测试包；优先带 release 字样的包
        val apk = assets.filter { it.name.endsWith(".apk", ignoreCase = true) && !it.name.contains("debug", true) }
            .sortedBy { if (it.name.contains("release", true)) 0 else 1 }
            .firstOrNull() ?: return null
        val version = normalizeVersion(tag.ifBlank { apk.name })
        if (version.isBlank()) return null
        return UpdateInfo(
            versionName = version,
            tagName = tag,
            notes = root.optString("body").trim().take(2000),
            htmlUrl = root.optString("html_url"),
            apkUrl = apk.url,
            apkApiUrl = apk.apiUrl.ifBlank { apk.url },
            apkSha256 = apk.digest.removePrefix("sha256:").trim(),
            apkName = apk.name,
            apkSize = apk.size
        )
    }
}
