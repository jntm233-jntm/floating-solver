package com.jntm233.solver.ui

import android.app.Activity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jntm233.solver.R

@Composable
fun OnboardingScreen(
    permissions: PermissionState,
    initialKey: String,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onRequestPermission: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddShortcut: () -> Unit,
    onAddQuickTile: () -> Unit,
    onAgreed: () -> Unit,
    onKeySaved: (String) -> Unit,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val c = AppColors
    var step by remember { mutableStateOf(0) }
    var key by remember { mutableStateOf(initialKey) }
    var showKey by remember { mutableStateOf(false) }
    var keyError by remember { mutableStateOf<String?>(null) }
    var legalTab by remember { mutableStateOf(0) }
    var showDeclineConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step > 0 || canGoBack) {
                CircleIconButton(onClick = { if (step > 0) step-- else onBack() }, size = 38.dp) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = c.text, modifier = Modifier.size(19.dp))
                }
            } else {
                Image(
                    painterResource(R.drawable.ic_launcher),
                    contentDescription = null,
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                )
            }
            Spacer(Modifier.size(9.dp))
            Text("悬浮窗搜题", color = c.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${step + 1} / 4", color = c.textSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        // 步骤进度（当前段加高、颜色渐变）
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { i ->
                val active = i <= step
                val barColor by animateColorAsState(if (active) c.primary else c.outline, tween(300), label = "stepColor")
                val barHeight by animateDpAsState(if (i == step) 6.dp else 4.dp, tween(260), label = "stepHeight")
                Box(
                    Modifier
                        .weight(1f)
                        .height(barHeight)
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
        Spacer(Modifier.height(22.dp))

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState > initialState
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(330)) { it * dir / 3 } + fadeIn(tween(260))) togetherWith
                    (slideOutHorizontally(tween(260)) { -it * dir / 3 } + fadeOut(tween(160)))
            },
            label = "onboardingStep"
        ) { currentStep ->
            Column(Modifier.fillMaxWidth()) {
                when (currentStep) {
                    0 -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Image(
                                painterResource(R.drawable.ic_launcher),
                                contentDescription = null,
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(20.dp))
                            )
                            Column {
                                Text("欢迎使用悬浮窗搜题", color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Text("截屏，AI 作答，自动点击。", color = c.textSecondary, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                FeatureRow("◎", "一键截屏", "点悬浮球，读取当前题目")
                                FeatureRow("AI", "DeepSeek 作答", "选择、判断、混合题型都能答")
                                FeatureRow("✓", "自动点选", "答案出来前，先帮你点好")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        // 完整用户协议 / 免责声明（可切换、可滚动）
                        Segmented(LEGAL_TABS, LEGAL_TABS[legalTab], modifier = Modifier.fillMaxWidth()) { label ->
                            legalTab = LEGAL_TABS.indexOf(label).coerceAtLeast(0)
                        }
                        Spacer(Modifier.height(10.dp))
                        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(15.dp)) {
                            AnimatedContent(
                                targetState = legalTab,
                                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                                label = "onboardingLegalTab"
                            ) { tab ->
                                LegalDocument(
                                    sections = if (tab == 0) USER_AGREEMENT_SECTIONS else SOLVER_DISCLAIMER_SECTIONS,
                                    intro = if (tab == 0) "欢迎使用「悬浮窗搜题」。在使用前，请仔细阅读并同意以下条款：" else "欢迎使用「悬浮窗搜题」。使用前请仔细阅读并确认以下内容：",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(300.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(end = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton(text = "同意并继续", onClick = {
                            onAgreed()
                            step = 1
                        }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点击即表示你已阅读并同意《用户协议》与《悬浮窗搜题免责声明》",
                            color = c.textSecondary, fontSize = 11.sp, lineHeight = 16.sp,
                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(2.dp))
                        TextButton(onClick = {
                            if (canGoBack) onBack() else showDeclineConfirm = true
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (canGoBack) "返回" else "不同意", color = c.textSecondary, fontSize = 13.sp)
                        }
                    }

                    1 -> {
                        StepTitle("连接 DeepSeek", "用你的 DeepSeek API Key 识别题目并作答。")
                        Spacer(Modifier.height(18.dp))
                        NumberedTip("1", "打开 DeepSeek 开放平台，登录你的账号")
                        Spacer(Modifier.height(10.dp))
                        NumberedTip("2", "在 API keys 页面创建并复制一个 Key")
                        Spacer(Modifier.height(10.dp))
                        NumberedTip("3", "粘贴到下方，点「下一步」")
                        Spacer(Modifier.height(14.dp))
                        SolCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = c.primarySoft,
                            shape = RoundedCornerShape(16.dp),
                            padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            onClick = { onOpenUrl(DEEPSEEK_API_KEYS_URL) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("打开 DeepSeek 获取 API Key", color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        // 账户余额提醒
                        SolCard(
                            modifier = Modifier.fillMaxWidth(),
                            color = c.warningSoft,
                            shape = RoundedCornerShape(16.dp),
                            padding = PaddingValues(14.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("账户余额提醒", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "DeepSeek API 按量计费。无余额时无法作答；建议充值 1–2 元，足够使用一学期。",
                                    color = c.textSecondary, fontSize = 13.sp, lineHeight = 20.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("DeepSeek API Key", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = key,
                            onValueChange = {
                                key = it.trim()
                                keyError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("sk-...", color = c.textSecondary.copy(alpha = 0.6f), fontSize = 14.sp) },
                            singleLine = true,
                            isError = keyError != null,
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
                                errorBorderColor = c.danger,
                                cursorColor = c.primary
                            )
                        )
                        if (keyError != null) {
                            Text(keyError!!, color = c.danger, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("仅保存在本机 · Keystore 加密", color = c.textSecondary, fontSize = 11.sp)
                        Spacer(Modifier.height(22.dp))
                        PrimaryButton(
                            text = "下一步",
                            onClick = {
                                if (key.isBlank()) {
                                    keyError = "请填写 API Key（可点上方按钮去获取）"
                                } else {
                                    focusManager.clearFocus()
                                    onKeySaved(key.trim())
                                    step = 2
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    2 -> {
                        StepTitle("开启权限", "悬浮窗必开；无障碍仅供自动点击与隐藏模式使用。")
                        Spacer(Modifier.height(18.dp))
                        PermissionCard(
                            title = "悬浮窗",
                            subtitle = "显示悬浮球与答案卡",
                            granted = permissions.overlay,
                            required = true,
                            onClick = { onRequestPermission(PermKeys.OVERLAY) }
                        )
                        Spacer(Modifier.height(10.dp))
                        PermissionCard(
                            title = "无障碍（可选）",
                            subtitle = "自动点击、隐藏模式时需要；不开也能看答案。系统设置 → 无障碍 → 已下载的应用 → 悬浮窗搜题",
                            granted = permissions.a11y,
                            required = false,
                            onClick = { onRequestPermission(PermKeys.A11Y) }
                        )
                        Spacer(Modifier.height(10.dp))
                        PermissionCard(
                            title = "通知",
                            subtitle = "保持搜题在后台运行（可选）",
                            granted = permissions.notifications,
                            required = false,
                            onClick = { onRequestPermission(PermKeys.NOTIFICATIONS) }
                        )
                        Spacer(Modifier.height(14.dp))
                        Text("截屏授权在首次开启搜题时弹出，点「允许」即可。", color = c.textSecondary, fontSize = 12.sp)
                        Spacer(Modifier.height(22.dp))
                        val canNext = permissions.overlay
                        PrimaryButton(
                            text = "下一步",
                            onClick = { step = 3 },
                            enabled = canNext,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!canNext) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "请先开启悬浮窗权限",
                                color = c.textSecondary, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                            )
                        }
                    }

                    else -> {
                        var appeared by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { appeared = true }
                        Spacer(Modifier.height(8.dp))
                        AnimatedVisibility(
                            visible = appeared,
                            enter = scaleIn(
                                initialScale = 0.55f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
                            ) + fadeIn(tween(260)),
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Box(
                                Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(c.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(42.dp))
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            "设置完成",
                            color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "可以开始搜题了。",
                            color = c.textSecondary, fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(22.dp))
                        SolCard(modifier = Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SummaryRow("DeepSeek 已连接", key.isNotBlank())
                                SummaryRow("悬浮窗已开启", permissions.overlay)
                                SummaryRow(if (permissions.a11y) "无障碍已开启" else "无障碍未开启（可选）", permissions.a11y, optional = true)
                                SummaryRow(if (permissions.notifications) "通知已开启" else "通知未开启（可选）", permissions.notifications, optional = true)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("回到主页点「开启悬浮窗搜题」→ 允许屏幕录制，之后点悬浮球搜题。", color = c.textSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                        Spacer(Modifier.height(14.dp))
                        Text("快捷方式（可选）", color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OnboardShortcutButton(Icons.Default.Add, "添加到桌面", Modifier.weight(1f)) { onAddShortcut() }
                            OnboardShortcutButton(Icons.Default.Notifications, "通知栏开关", Modifier.weight(1f)) { onAddQuickTile() }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("之后可在 设置 → 快捷方式 再次添加", color = c.textSecondary, fontSize = 11.sp)
                        Spacer(Modifier.height(20.dp))
                        PrimaryButton(
                            text = "完成，去开启搜题",
                            onClick = {
                                if (key.isNotBlank()) onKeySaved(key.trim())
                                onFinish()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showDeclineConfirm) {
        AlertDialog(
            onDismissRequest = { showDeclineConfirm = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = c.surface,
            title = { Text("不同意用户协议", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("不同意将无法使用本应用，是否退出？", color = c.textSecondary, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    showDeclineConfirm = false
                    (context as? Activity)?.finish()
                }) { Text("退出", color = c.danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeclineConfirm = false }) { Text("再看看", color = c.primary) }
            }
        )
    }
}

@Composable
private fun StepTitle(title: String, subtitle: String) {
    val c = AppColors
    Text(title, color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(5.dp))
    Text(subtitle, color = c.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
}

@Composable
private fun FeatureRow(symbol: String, title: String, subtitle: String) {
    val c = AppColors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.primarySoft),
            contentAlignment = Alignment.Center
        ) { Text(symbol, color = c.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        Column {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NumberedTip(number: String, text: String) {
    val c = AppColors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(c.primarySoft),
            contentAlignment = Alignment.Center
        ) { Text(number, color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        Text(text, color = c.text, fontSize = 14.sp)
    }
}

@Composable
private fun PermissionCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    required: Boolean,
    onClick: () -> Unit
) {
    val c = AppColors
    val bg by animateColorAsState(if (granted) c.successSoft.copy(alpha = 0.55f) else c.surface, tween(320), label = "permCardBg")
    val dotColor by animateColorAsState(
        if (granted) c.success else if (required) c.warning else c.textSecondary,
        tween(320), label = "permCardDot"
    )
    SolCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(15.dp),
        color = bg,
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Dot(dotColor, 9.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = c.textSecondary, fontSize = 12.sp, lineHeight = 18.sp)
            }
            AnimatedContent(
                targetState = granted,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(130)) },
                label = "permCardState"
            ) { ok ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (ok) "已开启" else "去开启",
                        color = if (ok) c.success else c.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!ok) {
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = c.primary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryRow(text: String, ok: Boolean, optional: Boolean = false) {
    val c = AppColors
    val circleColor by animateColorAsState(if (ok) c.successSoft else c.field, tween(300), label = "sumCircle")
    val markColor by animateColorAsState(if (ok) c.success else c.textSecondary, tween(300), label = "sumMark")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(circleColor),
            contentAlignment = Alignment.Center
        ) {
            Text(if (ok) "✓" else "·", color = markColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, color = if (ok || optional) c.text else c.textSecondary, fontSize = 14.sp)
    }
}

@Composable
private fun OnboardShortcutButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = AppColors
    SolCard(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        padding = PaddingValues(horizontal = 8.dp, vertical = 11.dp),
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
