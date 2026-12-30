package com.jntm233.solver.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jntm233.solver.QuestionOverlayService
import com.jntm233.solver.QuizClickAccessibilityService
import com.jntm233.solver.ShortcutHelper
import com.jntm233.solver.SolverPrefs
import com.jntm233.solver.update.UpdateCheckResult
import com.jntm233.solver.update.UpdateInfo
import com.jntm233.solver.update.UpdateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

enum class AppScreen { Home, Settings, Onboarding }

data class PermissionState(
    val overlay: Boolean = false,
    val a11y: Boolean = false,
    val notifications: Boolean = false
) {
    val ready: Boolean get() = overlay
}

object PermKeys {
    const val OVERLAY = "overlay"
    const val A11Y = "a11y"
    const val NOTIFICATIONS = "notifications"
}

data class UpdateUiState(
    val checking: Boolean = false,
    val info: UpdateInfo? = null,
    val message: String? = null,
    val dialogVisible: Boolean = false,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val downloadedPath: String? = null,
    val error: String? = null,
    val installMessage: String? = null
)

const val DEEPSEEK_API_KEYS_URL = "https://platform.deepseek.com/api_keys"

fun appVersionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull() ?: "1.0.0"

private fun toast(context: Context, msg: String) {
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}

private fun createSolverCaptureIntent(context: Context): Intent {
    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    return if (Build.VERSION.SDK_INT >= 34) {
        mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
    } else {
        mpm.createScreenCaptureIntent()
    }
}

private fun readPermissions(ctx: Context): PermissionState = PermissionState(
    overlay = Settings.canDrawOverlays(ctx),
    a11y = QuizClickAccessibilityService.isEnabled(ctx),
    notifications = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
)

@Composable
fun SolverApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var onboarded by remember { mutableStateOf(SolverPrefs.isOnboardingDone(context)) }
    var screen by remember { mutableStateOf(if (onboarded) AppScreen.Home else AppScreen.Onboarding) }
    var perms by remember { mutableStateOf(readPermissions(context)) }
    var running by remember { mutableStateOf(QuestionOverlayService.isRunning) }
    var apiKeySet by remember { mutableStateOf(SolverPrefs.getApiKey(context).isNotBlank()) }
    var update by remember { mutableStateOf(UpdateUiState()) }
    var autoInstallOnResume by remember { mutableStateOf(false) }
    var showLegal by remember { mutableStateOf(false) }
    var startupChecked by remember { mutableStateOf(false) }
    val versionName = remember(context) { appVersionName(context) }

    LaunchedEffect(Unit) {
        while (isActive) {
            perms = readPermissions(context)
            running = QuestionOverlayService.isRunning
            apiKeySet = SolverPrefs.getApiKey(context).isNotBlank()
            delay(700)
        }
    }

    // ---------- 截屏授权 → 启动/关闭悬浮窗 ----------
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val intent = Intent(context, QuestionOverlayService::class.java).apply {
                action = QuestionOverlayService.ACTION_START
                putExtra(QuestionOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(QuestionOverlayService.EXTRA_DATA, data)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onSuccess { running = true }
                .onFailure { toast(context, "启动失败，请重试") }
        } else {
            toast(context, "未授权截屏，未开启")
        }
    }

    fun startSolver() {
        if (running) return
        // 无障碍不再阻塞普通/极简模式；默认不自动点击，开启自动点击时才按需授权
        val ready = perms.overlay && SolverPrefs.getApiKey(context).isNotBlank() &&
            SolverPrefs.isDisclaimerAccepted(context) && onboarded
        if (!ready) {
            screen = if (!onboarded) AppScreen.Onboarding else AppScreen.Settings
            return
        }
        try {
            captureLauncher.launch(createSolverCaptureIntent(context))
        } catch (_: Exception) {
            toast(context, "无法发起截屏授权，请重试")
        }
    }

    fun stopSolver() {
        runCatching { context.stopService(Intent(context, QuestionOverlayService::class.java)) }
        running = false
    }

    fun refreshStyleIfRunning() {
        if (running) {
            runCatching {
                context.startService(
                    Intent(context, QuestionOverlayService::class.java)
                        .setAction(QuestionOverlayService.ACTION_REFRESH_STYLE)
                )
            }
        }
    }

    // ---------- 权限 ----------
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        perms = readPermissions(context)
    }
    fun openPermission(kind: String) {
        try {
            when (kind) {
                PermKeys.OVERLAY -> context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                )
                PermKeys.A11Y -> {
                    toast(context, "请开启「悬浮窗搜题 · 选择题自动点击」")
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                PermKeys.NOTIFICATIONS -> {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                    if (Build.VERSION.SDK_INT >= 33 && !granted) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                }
            }
        } catch (_: Exception) {
            toast(context, "无法打开系统设置")
        }
    }

    fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            toast(context, "没有可用浏览器")
        }
    }

    fun addHomeShortcut() {
        toast(context, ShortcutHelper.pinHomeShortcut(context))
    }

    fun addQuickTile() {
        ShortcutHelper.requestQuickTile(context) { msg -> toast(context, msg) }
    }

    // ---------- 检查更新 ----------
    fun runUpdateCheck(manual: Boolean, showDialogOnFound: Boolean) {
        if (update.checking || update.downloading) return
        update = update.copy(checking = true, message = null, error = null)
        scope.launch {
            // 启动时网络可能尚未就绪：自动重试最多 3 次；手动检查只试一次并显示结果。
            val attempts = if (manual) 1 else 3
            var result: UpdateCheckResult = UpdateCheckResult.Failed("未知错误")
            for (i in 0 until attempts) {
                result = UpdateManager.check(versionName)
                android.util.Log.i("KcbSolver", "update check manual=$manual attempt=${i + 1} result=$result")
                if (result !is UpdateCheckResult.Failed) break
                if (i < attempts - 1) delay(2500)
            }
            update = when (result) {
                is UpdateCheckResult.Available -> update.copy(
                    checking = false,
                    info = result.info,
                    message = null,
                    dialogVisible = showDialogOnFound || update.dialogVisible
                )
                is UpdateCheckResult.Latest -> update.copy(
                    checking = false,
                    info = null,
                    message = if (manual) "已是最新版本" else null,
                    dialogVisible = false
                )
                is UpdateCheckResult.Failed -> update.copy(
                    checking = false,
                    message = if (manual) "检查失败：${result.message}" else null
                )
            }
        }
    }

    fun attemptInstall(file: File) {
        if (!file.exists()) {
            update = update.copy(installMessage = "安装包不存在，请重新下载")
            return
        }
        if (!UpdateManager.canInstall(context)) {
            autoInstallOnResume = true
            update = update.copy(installMessage = "请允许「安装未知应用」，返回后会自动继续")
            if (!UpdateManager.openInstallPermission(context)) {
                autoInstallOnResume = false
                update = update.copy(installMessage = "请到系统设置允许安装未知应用后重试")
            }
            return
        }
        autoInstallOnResume = false
        val ok = UpdateManager.installApk(context, file)
        update = update.copy(
            installMessage = if (ok) "已打开系统安装界面，请确认安装" else "无法打开安装器，请重试"
        )
    }

    fun startDownload() {
        val info = update.info ?: return
        if (update.downloading) return
        update = update.copy(
            downloading = true, progress = 0, error = null,
            installMessage = null, downloadedPath = null
        )
        scope.launch {
            try {
                val file = UpdateManager.download(context, info) { pct ->
                    update = update.copy(progress = pct)
                }
                update = update.copy(
                    downloading = false, progress = 100,
                    downloadedPath = file.absolutePath, installMessage = "下载完成，准备安装…"
                )
                attemptInstall(file)
            } catch (e: Exception) {
                update = update.copy(
                    downloading = false,
                    error = "下载失败：${e.message?.take(40) ?: "网络错误"}"
                )
            }
        }
    }

    // 从「安装未知应用」设置页返回时，自动继续安装
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, autoInstallOnResume, update.downloadedPath) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && autoInstallOnResume) {
                val path = update.downloadedPath
                if (path != null && UpdateManager.canInstall(context)) {
                    autoInstallOnResume = false
                    attemptInstall(File(path))
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 启动时自动检查更新（开关默认开启）
    // 注意：startupChecked 不能作为 LaunchedEffect 的 key，否则设置它会取消本次协程，导致检查不执行。
    LaunchedEffect(onboarded, screen) {
        if (onboarded && screen != AppScreen.Onboarding && !startupChecked) {
            startupChecked = true
            if (SolverPrefs.isCheckUpdateOnStart(context)) {
                delay(800)
                runUpdateCheck(manual = false, showDialogOnFound = true)
            }
        }
    }

    val rerunWizard = screen == AppScreen.Onboarding && onboarded
    BackHandler(enabled = screen == AppScreen.Settings || rerunWizard) {
        screen = AppScreen.Home
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColors.background)
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(320)) { it * dir / 5 } + fadeIn(tween(280))) togetherWith
                    (slideOutHorizontally(tween(260)) { -it * dir / 5 } + fadeOut(tween(180)))
            },
            label = "screens"
        ) { current ->
            when (current) {
                AppScreen.Onboarding -> OnboardingScreen(
                    permissions = perms,
                    initialKey = remember { SolverPrefs.getApiKey(context) },
                    canGoBack = rerunWizard,
                    onBack = { screen = AppScreen.Home },
                    onRequestPermission = { openPermission(it) },
                    onOpenUrl = { openUrl(it) },
                    onAddShortcut = { addHomeShortcut() },
                    onAddQuickTile = { addQuickTile() },
                    onAgreed = { SolverPrefs.setDisclaimerAccepted(context) },
                    onKeySaved = { key ->
                        SolverPrefs.setApiKey(context, key)
                        apiKeySet = key.isNotBlank()
                    },
                    onFinish = {
                        SolverPrefs.setOnboardingDone(context, true)
                        onboarded = true
                        screen = AppScreen.Home
                    }
                )
                AppScreen.Home -> HomeScreen(
                    running = running,
                    permissions = perms,
                    apiKeySet = apiKeySet,
                    onboardingDone = onboarded,
                    versionName = versionName,
                    update = update,
                    onToggleRunning = { if (running) stopSolver() else startSolver() },
                    onOpenSettings = { screen = AppScreen.Settings },
                    onOpenWizard = { screen = AppScreen.Onboarding },
                    onOpenPermission = { openPermission(it) },
                    onAddShortcut = { addHomeShortcut() },
                    onAddQuickTile = { addQuickTile() },
                    onStyleChanged = { refreshStyleIfRunning() },
                    onOpenUpdate = { if (update.info != null) update = update.copy(dialogVisible = true) }
                )
                AppScreen.Settings -> SettingsScreen(
                    permissions = perms,
                    versionName = versionName,
                    update = update,
                    onBack = { screen = AppScreen.Home },
                    onOpenPermission = { openPermission(it) },
                    onCheckUpdate = { runUpdateCheck(manual = true, showDialogOnFound = true) },
                    onOpenUpdate = { if (update.info != null) update = update.copy(dialogVisible = true) },
                    onRerunWizard = { screen = AppScreen.Onboarding },
                    onShowLegal = { showLegal = true },
                    onAddShortcut = { addHomeShortcut() },
                    onAddQuickTile = { addQuickTile() },
                    onOpenUrl = { openUrl(it) },
                    onPrefsChanged = { apiKeySet = SolverPrefs.getApiKey(context).isNotBlank() }
                )
            }
        }

        if (update.dialogVisible && update.info != null) {
            UpdateDialog(
                state = update,
                onDismiss = { if (!update.downloading) update = update.copy(dialogVisible = false) },
                onDownload = { startDownload() },
                onInstall = {
                    val path = update.downloadedPath
                    if (path != null) attemptInstall(File(path)) else startDownload()
                }
            )
        }

        if (showLegal) {
            LegalDialog(initialTab = 0, onDismiss = { showLegal = false })
        }
    }
}

@Composable
private fun UpdateDialog(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit
) {
    val info = state.info ?: return
    val c = AppColors
    Dialog(onDismissRequest = onDismiss) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        AnimatedVisibility(
            visible = shown,
            enter = fadeIn(tween(220)) + scaleIn(
                initialScale = 0.9f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(c.surface)
                    .padding(22.dp)
            ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(c.primarySoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = c.primary, modifier = Modifier.size(22.dp))
                }
                Column {
                    Text("发现新版本", color = c.textSecondary, fontSize = 12.sp)
                    Text("v${info.versionName}", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            val notes = info.notes.lines()
                .dropWhile {
                    val t = it.trim()
                    t.isEmpty() || t.equals(info.tagName, true) || t.equals("v${info.versionName}", true)
                }
                .joinToString("\n").trim().ifBlank { "细节优化与问题修复。" }
            Text(
                notes,
                color = c.textSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 170.dp)
                    .verticalScroll(rememberScrollState())
            )
            Spacer(Modifier.height(16.dp))
            if (state.downloading) {
                LinearProgressIndicator(
                    progress = { state.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = c.primary,
                    trackColor = c.field
                )
                Spacer(Modifier.height(8.dp))
                Text("下载中 ${state.progress}%", color = c.textSecondary, fontSize = 12.sp)
            }
            state.error?.let {
                Text(it, color = c.danger, fontSize = 12.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(8.dp))
            }
            state.installMessage?.let {
                Text(it, color = c.textSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(8.dp))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!state.downloading) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("稍后", color = c.textSecondary)
                    }
                }
                val label = when {
                    state.downloading -> "下载中…"
                    state.downloadedPath != null -> "安装"
                    state.error != null -> "重试"
                    else -> "下载并安装"
                }
                PrimaryButton(
                    text = label,
                    onClick = {
                        when {
                            state.downloading -> Unit
                            state.downloadedPath != null || state.error != null -> onInstall()
                            else -> onDownload()
                        }
                    },
                    enabled = !state.downloading,
                    height = 44.dp,
                    modifier = Modifier.weight(1.35f)
                )
            }
            if (!state.downloading && state.downloadedPath == null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "APK 大小约 ${formatBytes(info.apkSize)} · 下载后自动调起安装",
                    color = c.textSecondary, fontSize = 11.sp
                )
            }
            }
        }
    }
}

fun formatBytes(size: Long): String {
    if (size <= 0) return "未知"
    val mb = size / 1024.0 / 1024.0
    return if (mb >= 1) "%.1f MB".format(mb) else "${(size / 1024)} KB"
}
