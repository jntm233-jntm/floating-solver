package com.jntm233.solver

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.jntm233.solver.R

/**
 * 通知栏快捷开关（Quick Settings Tile）「搜题」：
 *  - 未运行：点一下 → 启动 SolverShortcutActivity 完成悬浮窗/截屏授权并开启；
 *  - 运行中：点一下 → 直接关闭悬浮窗搜题服务。
 * 用户可在通知栏/快捷设置编辑里添加本开关。
 */
class SolverTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (QuestionOverlayService.isRunning) {
            runCatching { stopService(Intent(this, QuestionOverlayService::class.java)) }
            updateTile()
            return
        }
        val intent = Intent(this, SolverShortcutActivity::class.java).apply {
            action = SolverShortcutActivity.ACTION_SOLVER_SHORTCUT
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val pending = PendingIntent.getActivity(
                    this, 201, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (e: Exception) {
            android.util.Log.w("KcbSolver", "tile start failed: ${e.message}")
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val running = QuestionOverlayService.isRunning
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "搜题"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (running) "悬浮窗搜题 · 已开启" else "点一下开启悬浮窗搜题"
        }
        runCatching { tile.icon = Icon.createWithResource(this, R.drawable.ic_solver_tile) }
        runCatching { tile.updateTile() }
    }
}
