package com.jntm233.solver

import android.content.Context
import com.jntm233.solver.data.CredentialsStore

/** 悬浮窗搜题设置：普通项存 SharedPreferences，API Key 用 Android Keystore 加密保存。 */
object SolverPrefs {
    const val THINKING_OFF = "none"
    const val THINKING_LOW = "low"
    const val THINKING_HIGH = "high"
    const val THINKING_MAX = "max"
    val THINKING_OPTIONS = listOf(THINKING_OFF, THINKING_LOW, THINKING_HIGH, THINKING_MAX)

    const val ENDPOINT = "https://api.deepseek.com/chat/completions"
    const val MODEL = "deepseek-flash"
    const val DISCLAIMER_VERSION = 1

    /** GitHub 更新源；发布新版本时只需在仓库创建 Release（附 APK）并更新版本号。 */
    const val GITHUB_OWNER = "jntm233-jntm"
    const val GITHUB_REPO = "floating-solver"

    fun thinkingLabel(value: String): String = when (value) {
        THINKING_OFF -> "关闭"
        THINKING_LOW -> "低"
        THINKING_HIGH -> "高"
        THINKING_MAX -> "最高"
        else -> "低"
    }

    fun thinkingHint(value: String): String = when (value) {
        THINKING_OFF -> "直接作答，最快"
        THINKING_LOW -> "轻量思考，日常够用"
        THINKING_HIGH -> "深入思考，适合理科"
        THINKING_MAX -> "最充分思考，较慢"
        else -> ""
    }

    fun getThinking(context: Context): String {
        val v = prefs(context).getString("thinking", THINKING_LOW) ?: THINKING_LOW
        return if (v in THINKING_OPTIONS) v else THINKING_LOW
    }

    fun setThinking(context: Context, value: String) = prefs(context).edit().putString("thinking", value).apply()

    fun isWebSearch(context: Context): Boolean = prefs(context).getBoolean("web_search", true)
    fun setWebSearch(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean("web_search", enabled).apply()

    /** false=简略（只给答案）；true=详细（答案速览 + 解析）。 */
    fun isDetailed(context: Context): Boolean = prefs(context).getBoolean("answer_detailed", false)
    fun setDetailed(context: Context, detailed: Boolean) = prefs(context).edit().putBoolean("answer_detailed", detailed).apply()

    /** 自动点击选项：默认关闭；开启时才需要无障碍权限。 */
    fun isAutoClick(context: Context): Boolean = prefs(context).getBoolean("auto_click", false)
    fun setAutoClick(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean("auto_click", enabled).apply()

    /** 极简模式：小灰球（无图标）+ 小答案卡。 */
    fun isMinimal(context: Context): Boolean = prefs(context).getBoolean("minimal_mode", false)
    fun setMinimal(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean("minimal_mode", enabled).apply()

    /** 隐藏模式：长按状态栏 + 底部横幅。 */
    fun isStealth(context: Context): Boolean = prefs(context).getBoolean("stealth_mode", false)
    fun setStealth(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean("stealth_mode", enabled).apply()

    fun getApiKey(context: Context): String = runCatching { CredentialsStore(context).loadAiApiKey() }.getOrDefault("")
    fun setApiKey(context: Context, value: String) { runCatching { CredentialsStore(context).saveAiApiKey(value) } }

    fun isDisclaimerAccepted(context: Context): Boolean =
        prefs(context).getInt("disclaimer_accepted_version", 0) >= DISCLAIMER_VERSION

    fun setDisclaimerAccepted(context: Context) = prefs(context).edit().putInt("disclaimer_accepted_version", DISCLAIMER_VERSION).apply()

    /** 首次设置向导是否已完成。 */
    fun isOnboardingDone(context: Context): Boolean = prefs(context).getBoolean("onboarding_done", false)
    fun setOnboardingDone(context: Context, done: Boolean = true) = prefs(context).edit().putBoolean("onboarding_done", done).apply()

    /** 启动时自动检查更新，默认开启。 */
    fun isCheckUpdateOnStart(context: Context): Boolean = prefs(context).getBoolean("check_update_on_start", true)
    fun setCheckUpdateOnStart(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean("check_update_on_start", enabled).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("solver_prefs", Context.MODE_PRIVATE)
}
