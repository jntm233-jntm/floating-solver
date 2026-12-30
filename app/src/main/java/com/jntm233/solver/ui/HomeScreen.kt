package com.jntm233.solver.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jntm233.solver.SolverPrefs
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    running: Boolean,
    permissions: PermissionState,
    apiKeySet: Boolean,
    onboardingDone: Boolean,
    versionName: String,
    update: UpdateUiState,
    onToggleRunning: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenPermission: (String) -> Unit,
    onAddShortcut: () -> Unit,
    onAddQuickTile: () -> Unit,
    onStyleChanged: () -> Unit,
    onOpenUpdate: () -> Unit
) {
    val context = LocalContext.current
    val c = AppColors
    val infinite = rememberInfiniteTransition(label = "heroPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "heroDotPulse"
    )

    var mode by remember {
        mutableStateOf(
            when {
                SolverPrefs.isStealth(context) -> "隐藏"
                SolverPrefs.isMinimal(context) -> "极简"
                else -> "普通"
            }
        )
    }
    var detailed by remember { mutableStateOf(SolverPrefs.isDetailed(context)) }
    var webSearch by remember { mutableStateOf(SolverPrefs.isWebSearch(context)) }
    var autoClick by remember { mutableStateOf(SolverPrefs.isAutoClick(context)) }
    var thinkingLabel by remember { mutableStateOf(SolverPrefs.thinkingLabel(SolverPrefs.getThinking(context))) }
    val thinkLabels = listOf("关闭", "低", "高", "最高")
    val thinkValues = listOf(
        SolverPrefs.THINKING_OFF, SolverPrefs.THINKING_LOW,
        SolverPrefs.THINKING_HIGH, SolverPrefs.THINKING_MAX
    )

    // 无障碍不可用时：把隐藏模式和自动点击切回关闭（启动等待 3 秒，避免系统重新绑定期间误切）
    LaunchedEffect(permissions.a11y) {
        if (!permissions.a11y && (mode == "隐藏" || autoClick)) {
            delay(3000)
            val revertHidden = mode == "隐藏"
            val revertAuto = autoClick
            if (!revertHidden && !revertAuto) return@LaunchedEffect
            var fallback = mode
            if (revertAuto) {
                autoClick = false
                SolverPrefs.setAutoClick(context, false)
            }
            if (revertHidden) {
                fallback = if (SolverPrefs.isMinimal(context)) "极简" else "普通"
                mode = fallback
                SolverPrefs.setStealth(context, false)
                SolverPrefs.setMinimal(context, fallback == "极简")
                onStyleChanged()
            }
            val msg = when {
                revertHidden && revertAuto -> "无障碍未开启，已关闭自动点击并切回${fallback}模式"
                revertHidden -> "无障碍未开启，已切回${fallback}模式"
                else -> "无障碍未开启，自动点击已关闭"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val missing = buildList {
        if (!onboardingDone) add("设置向导")
        else if (!apiKeySet) add("DeepSeek Key")
        if (!permissions.overlay) add("悬浮窗")
        if (mode == "隐藏" && !permissions.a11y) add("无障碍")
    }
    val ready = missing.isEmpty()
    val modeHint = when (mode) {
        "极简" -> "小灰球 + 紧凑答案卡"
        "隐藏" -> "长按状态栏，底部横幅显示答案"
        else -> "悬浮球 + 完整答案卡"
    }
    val heroTitle = if (running) {
        when (mode) {
            "极简" -> "小灰球已就绪"
            "隐藏" -> "长按状态栏搜题"
            else -> "悬浮球已就绪"
        }
    } else "准备好，就开始"
    val heroSubtitle = if (running) {
        when (mode) {
            "极简" -> "点小灰球，截屏搜题"
            "隐藏" -> "答案显示在屏幕底部横幅"
            else -> "点悬浮球，截屏搜题"
        }
    } else "开启后，悬浮球会出现在屏幕上"
    val heroHint = when {
        mode == "隐藏" && !permissions.a11y -> "隐藏模式需先开启无障碍"
        running -> when (mode) {
            "极简" -> "点小灰球搜题 · 长按关闭 · 可拖动"
            "隐藏" -> "长按状态栏触发 · 下拉仍可展开通知"
            else -> "点悬浮球搜题 · 长按关闭 · 可拖动"
        }
        !ready -> "还差：${missing.joinToString("、")}"
        autoClick && !permissions.a11y -> "自动点击未授权 · 仅显示答案"
        else -> "首次开启需授权屏幕录制"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        // 顶栏
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("悬浮窗搜题", color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
                Spacer(Modifier.height(2.dp))
                Text("截屏 · AI 作答 · 自动点击", color = c.textSecondary, fontSize = 13.sp)
            }
            CircleIconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "设置", tint = c.text, modifier = Modifier.size(21.dp))
            }
        }
        Spacer(Modifier.height(18.dp))

        // 主状态卡
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(c.gradientStart, c.gradientEnd)))
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.13f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 22.dp, y = (-8).dp)
                    .size(148.dp)
            )
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Dot(
                            color = if (running) Color(0xFF7CF2B0).copy(alpha = pulse) else Color.White.copy(alpha = 0.75f),
                            size = 7.dp
                        )
                        AnimatedContent(
                            targetState = running,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                            label = "runLabel"
                        ) { on ->
                            Text(
                                if (on) "运行中" else "未开启",
                                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("${mode}模式", color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp)
                }
                Spacer(Modifier.height(22.dp))
                AnimatedContent(
                    targetState = heroTitle,
                    transitionSpec = {
                        (slideInVertically(tween(260)) { it / 5 } + fadeIn(tween(220))) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 6 })
                    },
                    label = "heroTitle"
                ) { title ->
                    Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                AnimatedContent(
                    targetState = heroSubtitle,
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(140)) },
                    label = "heroSubtitle"
                ) { sub ->
                    Text(sub, color = Color.White.copy(alpha = 0.84f), fontSize = 14.sp)
                }
                Spacer(Modifier.height(20.dp))
                PrimaryButton(
                    text = if (running) "关闭悬浮窗" else if (ready) "开启悬浮窗搜题" else "完成设置",
                    onClick = if (!running && !ready) onOpenSettings else onToggleRunning,
                    modifier = Modifier.fillMaxWidth(),
                    container = Color.White,
                    content = c.primary,
                    leading = {
                        Icon(
                            if (running) Icons.Default.Close else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = c.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                AnimatedContent(
                    targetState = heroHint,
                    transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(140)) },
                    label = "heroHint"
                ) { hint ->
                    Text(hint, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // 权限状态
        SectionLabel("权限 · 点按管理")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PermissionPill("悬浮窗", permissions.overlay, true, Modifier.weight(1f)) { onOpenPermission(PermKeys.OVERLAY) }
            PermissionPill("无障碍", permissions.a11y, autoClick || mode == "隐藏", Modifier.weight(1f)) { onOpenPermission(PermKeys.A11Y) }
            PermissionPill("通知", permissions.notifications, false, Modifier.weight(1f)) { onOpenPermission(PermKeys.NOTIFICATIONS) }
        }

        // 快捷方式
        Spacer(Modifier.height(14.dp))
        SectionLabel("快捷方式")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShortcutPill(Icons.Default.Add, "添加到桌面", Modifier.weight(1f)) { onAddShortcut() }
            ShortcutPill(Icons.Default.Notifications, "通知栏开关", Modifier.weight(1f)) { onAddQuickTile() }
        }

        // 更新提示
        AnimatedVisibility(
            visible = update.info != null,
            enter = expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(140))
        ) {
            val info = update.info ?: return@AnimatedVisibility
            Column {
                Spacer(Modifier.height(14.dp))
                SolCard(
                    modifier = Modifier.fillMaxWidth(),
                    color = c.primarySoft,
                    padding = PaddingValues(14.dp),
                    onClick = onOpenUpdate
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(c.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = c.primary, modifier = Modifier.size(19.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text("发现新版本 v${info.versionName}", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("点此查看更新内容", color = c.textSecondary, fontSize = 12.sp)
                        }
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = c.primary)
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        SectionLabel("答题偏好")
        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Text("回答模式", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Segmented(listOf("普通", "极简", "隐藏"), mode) { label ->
                    if (label != mode) {
                        if (label == "隐藏" && !permissions.a11y) {
                            // 无障碍没开：不切到隐藏模式，保持原模式
                            Toast.makeText(context, "无障碍未开启，无法使用隐藏模式", Toast.LENGTH_SHORT).show()
                        } else {
                            mode = label
                            SolverPrefs.setStealth(context, label == "隐藏")
                            // 进入隐藏模式时保留上一次普通/极简选择，便于无障碍失效时切回
                            if (label != "隐藏") SolverPrefs.setMinimal(context, label == "极简")
                            onStyleChanged()
                        }
                    }
                }
                AnimatedContent(
                    targetState = modeHint,
                    transitionSpec = { fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 3 } togetherWith fadeOut(tween(130)) },
                    label = "modeHint"
                ) { hint -> Text(hint, color = c.textSecondary, fontSize = 12.sp) }
                ThinDivider()
                Text("答案详细度", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Segmented(listOf("简略", "详细"), if (detailed) "详细" else "简略") { label ->
                    detailed = label == "详细"
                    SolverPrefs.setDetailed(context, detailed)
                }
                AnimatedContent(
                    targetState = detailed,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(130)) },
                    label = "detailHint"
                ) { detail ->
                    Text(if (detail) "附答案速览与解析" else "只给最简答案", color = c.textSecondary, fontSize = 12.sp)
                }
                ThinDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("思考强度", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    AnimatedContent(
                        targetState = SolverPrefs.thinkingHint(thinkValues[thinkLabels.indexOf(thinkingLabel).coerceAtLeast(0)]),
                        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(130)) },
                        label = "thinkingHint"
                    ) { hint ->
                        Text(hint, color = c.textSecondary, fontSize = 11.sp)
                    }
                }
                Segmented(thinkLabels, thinkingLabel) { label ->
                    thinkingLabel = label
                    val i = thinkLabels.indexOf(label)
                    if (i >= 0) SolverPrefs.setThinking(context, thinkValues[i])
                }
                ThinDivider()
                ToggleRow("联网搜索", "需要时联网核对", webSearch) {
                    webSearch = it
                    SolverPrefs.setWebSearch(context, it)
                }
                ThinDivider()
                ToggleRow(
                    "自动点击选项",
                    when {
                        !autoClick -> "仅显示答案，不自动点选"
                        !permissions.a11y -> "需先开启无障碍（点上方权限）"
                        else -> "识别后直接点选"
                    },
                    autoClick
                ) {
                    autoClick = it
                    if (it && !permissions.a11y) {
                        // 无障碍没开：开关切回关闭
                        autoClick = false
                        SolverPrefs.setAutoClick(context, false)
                        Toast.makeText(context, "无障碍未开启，自动点击已关闭", Toast.LENGTH_SHORT).show()
                    } else {
                        SolverPrefs.setAutoClick(context, it)
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        Text(
            "v$versionName · 仅供学习辅助",
            color = c.textSecondary,
            fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun PermissionPill(
    label: String,
    granted: Boolean,
    required: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = AppColors
    val dotColor by animateColorAsState(
        targetValue = when {
            granted -> c.success
            required -> c.warning
            else -> c.textSecondary
        },
        animationSpec = tween(320),
        label = "permissionDot"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "pillPress")
    val bg by animateColorAsState(if (pressed) c.primarySoft else c.surface, tween(180), label = "pillBg")
    Row(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Dot(dotColor, 7.dp)
        Spacer(Modifier.size(6.dp))
        Text(label, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        if (!granted && required) {
            Spacer(Modifier.size(4.dp))
            Text("›", color = c.textSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ShortcutPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = AppColors
    SolCard(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        padding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.size(6.dp))
            Text(label, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}
