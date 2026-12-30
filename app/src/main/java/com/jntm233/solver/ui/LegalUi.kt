package com.jntm233.solver.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/** 可滚动的协议/免责声明正文（用户协议、悬浮窗搜题免责声明共用）。 */
@Composable
fun LegalDocument(
    sections: List<LegalSection>,
    modifier: Modifier = Modifier,
    intro: String? = null
) {
    val c = AppColors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "更新日期：$LEGAL_UPDATED    版本：v$LEGAL_VERSION",
            color = c.textSecondary,
            fontSize = 11.sp
        )
        if (!intro.isNullOrBlank()) {
            Text(intro, color = c.text, fontSize = 13.sp, lineHeight = 20.sp)
        }
        sections.forEach { section ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(section.title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(section.body, color = c.textSecondary, fontSize = 12.5.sp, lineHeight = 19.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 设置页查看完整《用户协议》/《悬浮窗搜题免责声明》的弹窗（可切换 Tab）。 */
@Composable
fun LegalDialog(initialTab: Int = 0, onDismiss: () -> Unit) {
    val c = AppColors
    var tab by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, LEGAL_TABS.lastIndex)) }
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
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(c.surface)
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("用户协议与免责声明", color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text("使用前请阅读以下完整条款", color = c.textSecondary, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Segmented(LEGAL_TABS, LEGAL_TABS[tab], modifier = Modifier.fillMaxWidth()) { label ->
                    tab = LEGAL_TABS.indexOf(label).coerceAtLeast(0)
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        modifier = Modifier.fillMaxSize(),
                        label = "legalTab"
                    ) { t ->
                        LegalDocument(
                            sections = if (t == 0) USER_AGREEMENT_SECTIONS else SOLVER_DISCLAIMER_SECTIONS,
                            intro = if (t == 0) "欢迎使用「悬浮窗搜题」。在使用前，请仔细阅读并同意以下条款：" else "欢迎使用「悬浮窗搜题」。使用前请仔细阅读并确认以下内容：",
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(end = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = "我知道了",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    height = 46.dp
                )
            }
        }
    }
}
