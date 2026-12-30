package com.jntm233.solver

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * 桌面快捷方式 / 通知栏快捷开关（QS Tile）的入口：
 * 无界面 Activity，依次完成：免责声明 / API Key 检查 → 悬浮窗权限 → 系统截屏授权 → 启动悬浮窗搜题前台服务。
 * 全程不启动 App 主界面：独立 taskAffinity，结束后回到桌面/原应用；
 * 未完成首次设置 / 未同意免责声明 / 未填 Key 时只用 Toast 提示并结束。
 */
class SolverShortcutActivity : Activity() {

    companion object {
        const val ACTION_SOLVER_SHORTCUT = "com.jntm233.solver.action.SOLVER_SHORTCUT"
        private const val REQ_OVERLAY = 521
        private const val REQ_CAPTURE = 522
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) begin()
    }

    private fun begin() {
        if (QuestionOverlayService.isRunning) {
            toast("悬浮窗搜题已在运行")
            close()
            return
        }
        if (!SolverPrefs.isOnboardingDone(this) || !SolverPrefs.isDisclaimerAccepted(this)) {
            toast("请先打开「悬浮窗搜题」完成首次设置")
            close()
            return
        }
        if (SolverPrefs.getApiKey(this).isBlank()) {
            toast("请先在「悬浮窗搜题」中填写 DeepSeek API Key")
            close()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("请允许悬浮窗权限")
            try {
                startActivityForResult(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    ),
                    REQ_OVERLAY
                )
            } catch (e: Exception) {
                toast("请到系统设置中允许悬浮窗权限")
                close()
            }
            return
        }
        requestCapture()
    }

    private fun requestCapture() {
        try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val intent = if (Build.VERSION.SDK_INT >= 34) {
                mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                mpm.createScreenCaptureIntent()
            }
            startActivityForResult(intent, REQ_CAPTURE)
        } catch (e: Exception) {
            toast("无法发起截屏授权，请重试")
            close()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            REQ_OVERLAY -> {
                if (Settings.canDrawOverlays(this)) {
                    requestCapture()
                } else {
                    toast("未允许悬浮窗权限，已取消")
                    close()
                }
            }
            REQ_CAPTURE -> {
                if (resultCode == RESULT_OK && data != null) {
                    val intent = Intent(this, QuestionOverlayService::class.java).apply {
                        action = QuestionOverlayService.ACTION_START
                        putExtra(QuestionOverlayService.EXTRA_RESULT_CODE, resultCode)
                        putExtra(QuestionOverlayService.EXTRA_DATA, data)
                    }
                    runCatching { ContextCompat.startForegroundService(this, intent) }
                        .onSuccess {
                            toast(
                                if (SolverPrefs.isStealth(this)) "已开启 · 长按状态栏搜题"
                                else "悬浮窗搜题已开启"
                            )
                            close()
                        }
                        .onFailure {
                            toast("启动悬浮窗失败，请重试")
                            close()
                        }
                } else {
                            toast("未授权截屏，未开启")
                    close()
                }
            }
            else -> {
                super.onActivityResult(requestCode, resultCode, data)
                close()
            }
        }
    }

    /**
     * 结束透明入口并移除其独立任务：回到用户原来的界面（桌面 / 其他 App），
     * 不会把后台的课程表 MainActivity 任务带到前台。
     */
    private fun close() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    private fun toast(text: String) {
        runCatching { Toast.makeText(this, text, Toast.LENGTH_SHORT).show() }
    }
}
