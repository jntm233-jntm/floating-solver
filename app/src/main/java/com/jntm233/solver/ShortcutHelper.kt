package com.jntm233.solver

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build

/** 桌面快捷方式 & 通知栏（快捷设置）开关。 */
object ShortcutHelper {
    const val PIN_ID = "solver_quick_pinned"

    /** 请求把「一键开启搜题」固定到桌面；返回给用户看的一句话结果。 */
    fun pinHomeShortcut(context: Context): String {
        return try {
            val sm = context.getSystemService(ShortcutManager::class.java)
            if (sm != null && sm.isRequestPinShortcutSupported) {
                val intent = Intent(context, SolverShortcutActivity::class.java)
                    .setAction(SolverShortcutActivity.ACTION_SOLVER_SHORTCUT)
                val info = ShortcutInfo.Builder(context, PIN_ID)
                    .setShortLabel("悬浮窗搜题")
                    .setLongLabel("一键开启悬浮窗搜题")
                    .setIcon(Icon.createWithResource(context, R.drawable.ic_solver_shortcut))
                    .setIntent(intent)
                    .build()
                if (sm.requestPinShortcut(info, null)) "请在桌面确认添加" else "桌面不支持直接添加，可长按应用图标"
            } else {
                "桌面不支持直接添加，可长按应用图标"
            }
        } catch (_: Exception) {
            "添加失败，可长按应用图标"
        }
    }

    /**
     * Android 13+ 直接请求系统把「悬浮窗搜题」加入通知栏快捷开关；
     * 更低版本或系统不支持时，提示用户手动在通知栏编辑里添加。
     * 结果通过 [onMessage] 回传（主线程）。
     */
    fun requestQuickTile(context: Context, onMessage: (String) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            return try {
                val sbm = context.getSystemService(Context.STATUS_BAR_SERVICE) as StatusBarManager
                sbm.requestAddTileService(
                    ComponentName(context, SolverTileService::class.java),
                    "悬浮窗搜题",
                    Icon.createWithResource(context, R.drawable.ic_solver_tile),
                    context.mainExecutor
                ) { result ->
                    onMessage(
                        when (result) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "通知栏开关已添加"
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "通知栏开关已存在"
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "未添加通知栏开关"
                            else -> "请下拉通知栏 → 编辑 → 添加「悬浮窗搜题」"
                        }
                    )
                }
                true
            } catch (_: Exception) {
                onMessage("请下拉通知栏 → 编辑 → 添加「悬浮窗搜题」")
                false
            }
        }
        onMessage("请下拉通知栏 → 编辑 → 添加「悬浮窗搜题」")
        return false
    }
}
