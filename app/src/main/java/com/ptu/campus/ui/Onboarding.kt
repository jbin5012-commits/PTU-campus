package com.ptu.campus.ui

import android.content.Context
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData

/**
 * 新手引导「是否已看过」的本机标记。
 *
 * 只看一个布尔值，不联网、不上传；跳过后不再自动弹出，用户可以在「我的」里重新打开。
 */
object OnboardingState {
    private const val PREFS = "ptu_onboarding"
    private const val KEY_DONE = "intro_done_v1"

    fun isDone(ctx: Context): Boolean =
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DONE, false) }
            .getOrDefault(true)

    fun markDone(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply()
        }
    }

    /** 「重新查看引导」：清掉标记，下次进入首页再弹一次。 */
    fun reset(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_DONE).apply()
        }
    }
}

/** 一步引导的当前状态。 */
private data class Step(
    val title: String,
    val payoff: String,
    val actionLabel: String,
    val done: Boolean,
    val icon: ImageVector,
)

private fun stepsOf(data: AppData): List<Step> = listOf(
    Step(
        title = "登录教务，同步课表",
        payoff = "同步后课表、考试安排、成绩都会自动更新，桌面小组件也能显示今天的课。",
        actionLabel = "去登录教务",
        done = data.jwLoggedIn && data.courses.isNotEmpty(),
        icon = Icons.Outlined.School,
    ),
    Step(
        title = "登录学习通，同步作业",
        payoff = "作业和考试截止时间会进入待办，配合提醒不会漏交。",
        actionLabel = "去登录学习通",
        done = data.chaoxingLoggedIn,
        icon = Icons.Outlined.MenuBook,
    ),
    Step(
        title = "按需配置生活服务",
        payoff = "校园网自动认证、快递取件提醒、一卡通与热水余额，都只在本机运行。",
        actionLabel = "去配置生活服务",
        done = data.net.account.isNotBlank() || data.parcels.isNotEmpty(),
        icon = Icons.Outlined.Wifi,
    ),
)

/**
 * 首次打开的引导层：可跳过、显示完成状态、每一步都能直接跳到对应页面。
 * 适配大字体：外层可滚动，行内文字不设固定高度。
 */
@Composable
fun OnboardingOverlay(
    data: AppData,
    onOpen: (Route) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val steps = stepsOf(data)
    val doneCount = steps.count { it.done }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bg.copy(alpha = 0.96f), p.bg))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.page, vertical = t.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            Text(
                "欢迎使用 PTU Campus",
                fontSize = t.type.title,
                fontWeight = FontWeight.Bold,
                color = p.text,
            )
            Text(
                "三步就能把课表、作业和生活服务配好；每一步都可以跳过，随时能在「我的」里重新打开。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = p.textDim,
            )
            Text(
                "已完成 $doneCount / ${steps.size} 步",
                fontSize = 12.sp,
                color = p.accent,
                fontWeight = FontWeight.SemiBold,
            )

            steps.forEachIndexed { index, step ->
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.md)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (step.done) p.greenSoft else p.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (step.done) Icons.Outlined.Check else step.icon,
                                contentDescription = null,
                                tint = if (step.done) p.green else p.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                step.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.text,
                            )
                            Text(
                                if (step.done) "已完成" else step.payoff,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = if (step.done) p.green else p.textDim,
                            )
                            if (!step.done) {
                                TextButton(
                                    onClick = {
                                        onDismiss()
                                        onOpen(routeForStep(index))
                                    },
                                    modifier = Modifier.heightIn(min = t.spacing.touch),
                                    contentPadding = PaddingValues(horizontal = 0.dp),
                                ) {
                                    Text(step.actionLabel, color = p.accent, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(t.spacing.sm))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = t.spacing.lg),
                ) {
                    Text("稍后再说", color = p.textDim, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
                GlassButton(
                    "开始使用",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1.2f),
                )
            }
            Text(
                "数据只保存在本机：不收集、不上传账号与验证码，任何一步都可以稍后再配置。",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = p.textDim,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 某一步的跳转目标；登录页与生活页分开，避免引导把用户丢到无关列表。 */
internal fun routeForStep(index: Int): Route = when (index) {
    0 -> Route.Jw
    1 -> Route.Chaoxing
    else -> Route.CampusNet
}
