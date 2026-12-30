package com.jntm233.solver.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jntm233.solver.SolverPrefs
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(
    permissions: PermissionState,
    versionName: String,
    update: UpdateUiState,
    onBack: () -> Unit,
    onOpenPermission: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUpdate: () -> Unit,
    onRerunWizard: () -> Unit,
    onShowLegal: () -> Unit,
    onAddShortcut: () -> Unit,
    onAddQuickTile: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onPrefsChanged: () -> Unit,
    onStyleChanged: () -> Unit
) {
    val context = LocalContext.current
    val c = AppColors
    var apiKey by remember { mutableStateOf(SolverPrefs.getApiKey(context)) }
    var showKey by remember { mutableStateOf(false) }
    var checkUpdateOnStart by remember { mutableStateOf(SolverPrefs.isCheckUpdateOnStart(context)) }
    var autoClick by remember { mutableStateOf(SolverPrefs.isAutoClick(context)) }
    val infinite = rememberInfiniteTransition(label = "refreshSpin")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Restart),
        label = "spinAngle"
    )

    LaunchedEffect(apiKey) {
        delay(400)
        SolverPrefs.setApiKey(context, apiKey)
        onPrefsChanged()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircleIconButton(onClick = onBack, size = 40.dp) {
                Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = c.text, modifier = Modifier.size(20.dp))
            }
            Text("设置", color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("v$versionName", color = c.textSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))

        // ---------- DeepSeek ----------
        SectionLabel("DEEPSEEK")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("API Key", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it.trim() },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("sk-...", color = c.textSecondary.copy(alpha = 0.65f), fontSize = 14.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(if (showKey) "隐藏" else "显示", color = c.primary, fontSize = 12.sp)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = c.text,
                        unfocusedTextColor = c.text,
                        focusedContainerColor = c.field,
                        unfocusedContainerColor = c.field,
                        focusedBorderColor = c.primary,
                        unfocusedBorderColor = c.outline,
                        cursorColor = c.primary
                    )
                )
                Text("仅保存在本机（Keystore 加密）", color = c.textSecondary, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { onOpenUrl(DEEPSEEK_API_KEYS_URL) },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                    ) {
                        Text("打开 DeepSeek 获取 API Key", color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
                SolCard(
                    modifier = Modifier.fillMaxWidth(),
                    color = c.warningSoft,
                    shape = RoundedCornerShape(14.dp),
                    padding = PaddingValues(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("账户余额提醒", color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "按量计费；余额为 0 无法作答。建议充值 1–2 元，足够使用一学期。",
                            color = c.textSecondary, fontSize = 12.sp, lineHeight = 18.sp
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))

        // ---------- 权限 ----------
        SectionLabel("权限")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            Column {
                PermissionRow(
                    title = "悬浮窗",
                    subtitle = "显示悬浮球与答案卡",
                    granted = permissions.overlay,
                    required = true,
                    onClick = { onOpenPermission(PermKeys.OVERLAY) }
                )
                ThinDivider()
                PermissionRow(
                    title = "无障碍",
                    subtitle = "自动点击选项",
                    granted = permissions.a11y,
                    required = true,
                    onClick = { onOpenPermission(PermKeys.A11Y) }
                )
                ThinDivider()
                PermissionRow(
                    title = "通知",
                    subtitle = "保持搜题运行",
                    granted = permissions.notifications,
                    required = false,
                    onClick = { onOpenPermission(PermKeys.NOTIFICATIONS) }
                )
            }
        }
        Spacer(Modifier.height(20.dp))

        // ---------- 搜题 ----------
        SectionLabel("搜题")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            ToggleRow("自动点击选项", "识别后直接点选；可关闭", autoClick) {
                autoClick = it
                SolverPrefs.setAutoClick(context, it)
                onStyleChanged()
            }
        }
        Spacer(Modifier.height(20.dp))

        // ---------- 更新 ----------
        SectionLabel("更新")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("启动时检查更新", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("有新版本时提示下载安装", color = c.textSecondary, fontSize = 12.sp)
                    }
                    AppSwitch(checked = checkUpdateOnStart, onCheckedChange = {
                        checkUpdateOnStart = it
                        SolverPrefs.setCheckUpdateOnStart(context, it)
                    })
                }
                ThinDivider()
                val updateSubtitle = when {
                    update.checking -> "检查中…"
                    update.downloading -> "下载中 ${update.progress}%"
                    update.info != null -> "发现 v${update.info!!.versionName}，点此查看"
                    !update.message.isNullOrBlank() -> update.message!!
                    else -> "当前 v$versionName"
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { if (update.info != null) onOpenUpdate() else onCheckUpdate() }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = null,
                        tint = c.primary,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = if (update.checking || update.downloading) angle else 0f }
                    )
                    Column(Modifier.weight(1f)) {
                        Text("检查更新", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        AnimatedContent(
                            targetState = updateSubtitle,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                            label = "updateSubtitle"
                        ) { text ->
                            Text(
                                text,
                                color = if (update.info != null) c.primary else c.textSecondary,
                                fontSize = 12.sp, lineHeight = 17.sp
                            )
                        }
                    }
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
                }
                ThinDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpenUrl("https://github.com/${SolverPrefs.GITHUB_OWNER}/${SolverPrefs.GITHUB_REPO}")
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("GitHub 项目", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("更新日志与源码", color = c.textSecondary, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
        Spacer(Modifier.height(20.dp))

        // ---------- 快捷方式 ----------
        SectionLabel("快捷方式")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            Column {
                SimpleRow("添加桌面快捷方式", "桌面一键开启悬浮窗搜题") { onAddShortcut() }
                ThinDivider()
                SimpleRow("添加通知栏开关", "通知栏快捷设置里添加「悬浮窗搜题」") { onAddQuickTile() }
            }
        }
        Spacer(Modifier.height(20.dp))

        // ---------- 其他 ----------
        SectionLabel("其他")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            Column {
                SimpleRow("重新运行设置向导", "重新填写 Key、检查权限") { onRerunWizard() }
                ThinDivider()
                SimpleRow("用户协议与免责声明", "查看完整条款") { onShowLegal() }
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            "v$versionName · 悬浮窗搜题",
            color = c.textSecondary,
            fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    required: Boolean,
    onClick: () -> Unit
) {
    val c = AppColors
    val dotColor by animateColorAsState(
        targetValue = if (granted) c.success else if (required) c.warning else c.textSecondary,
        animationSpec = tween(320),
        label = "settingPermissionDot"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(dotColor, 8.dp)
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(1.dp))
            Text(subtitle, color = c.textSecondary, fontSize = 12.sp)
        }
        AnimatedContent(
            targetState = granted,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(130)) },
            label = "settingPermissionState"
        ) { ok ->
            Text(
                if (ok) "已开启" else "去开启",
                color = if (ok) c.success else c.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun SimpleRow(title: String, subtitle: String, onClick: () -> Unit) {
    val c = AppColors
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(1.dp))
            Text(subtitle, color = c.textSecondary, fontSize = 12.sp)
        }
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
    }
}
