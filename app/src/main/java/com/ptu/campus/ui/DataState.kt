package com.ptu.campus.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.ptu.campus.sync.SyncHealthEntry
import com.ptu.campus.sync.SyncHealthStatus

/**
 * 页面空态要区分四种完全不同的处境:
 *  - 没登录（该做的是去登录，而不是「再同步一次」）；
 *  - 登录过期（凭据已失效，必须重新登录，盲目重试只会继续失败）；
 *  - 上次同步失败（凭据没问题，直接重试或看同步健康中心）；
 *  - 确实没有数据（同步正常但结果为空，比如放假期间没有作业）。
 *
 * 只按「列表是否为空」判断会让用户反复点「重试」却永远无效，这里把判断抽成纯函数以便单测。
 * 图标用 [StateIcon] 枚举表示，让这份判断逻辑不依赖 Compose，可以直接在 JVM 单测里跑。
 */
enum class DataScenario { NOT_LOGGED_IN, EXPIRED, SYNC_FAILED, EMPTY }

/** 空态图标。渲染时才映射成 Compose 的 ImageVector。 */
enum class StateIcon { LOCK, OFFLINE, SYNC_PROBLEM, EMPTY }

/** 由登录态与同步健康记录推出当前空态处境；[loggedIn] 为 null 表示该模块不需要登录。 */
fun scenarioOf(loggedIn: Boolean?, entry: SyncHealthEntry?): DataScenario = when {
    loggedIn == false -> DataScenario.NOT_LOGGED_IN
    entry?.status == SyncHealthStatus.EXPIRED -> DataScenario.EXPIRED
    entry?.status == SyncHealthStatus.FAILED -> DataScenario.SYNC_FAILED
    else -> DataScenario.EMPTY
}

/** 一个页面在某种处境下要展示的文案。 */
data class DataStateCopy(
    val title: String,
    val message: String?,
    val actionLabel: String,
    val icon: StateIcon,
)

/**
 * @param subject 模块名，例如「教务」「学习通」，用于拼出「还没有登录教务」这类句子。
 * @param emptyTitle / emptyAction 「确实没有数据」时的自定义文案。
 * @param error 最近的失败原因（已脱敏的短句），只在失败态展示。
 */
fun dataStateCopy(
    scenario: DataScenario,
    subject: String,
    emptyTitle: String,
    emptyAction: String,
    emptyMessage: String? = null,
    error: String? = null,
): DataStateCopy = when (scenario) {
    DataScenario.NOT_LOGGED_IN -> DataStateCopy(
        title = "还没有登录$subject",
        message = "登录后才会显示这里的真实数据，账号只保存在本机。",
        actionLabel = "去登录$subject",
        icon = StateIcon.LOCK,
    )
    DataScenario.EXPIRED -> DataStateCopy(
        title = "$subject 登录已过期",
        message = "本机保存的登录凭据已失效，重新登录一次即可继续同步。",
        actionLabel = "重新登录",
        icon = StateIcon.OFFLINE,
    )
    DataScenario.SYNC_FAILED -> DataStateCopy(
        title = "$subject 上次同步失败",
        message = error?.takeIf { it.isNotBlank() } ?: "可能是网络或对方系统临时异常，可以稍后重试。",
        actionLabel = "重新同步",
        icon = StateIcon.SYNC_PROBLEM,
    )
    DataScenario.EMPTY -> DataStateCopy(
        title = emptyTitle,
        message = emptyMessage,
        actionLabel = emptyAction,
        icon = StateIcon.EMPTY,
    )
}

/** 处境 → 图标。 */
fun iconFor(icon: StateIcon): ImageVector = when (icon) {
    StateIcon.LOCK -> Icons.Outlined.Lock
    StateIcon.OFFLINE -> Icons.Outlined.CloudOff
    StateIcon.SYNC_PROBLEM -> Icons.Outlined.SyncProblem
    StateIcon.EMPTY -> Icons.Outlined.Inbox
}

/** 带整卡背景的空态，直接放进页面列表即可。 */
@Composable
fun DataStateCard(
    scenario: DataScenario,
    subject: String,
    emptyTitle: String,
    emptyAction: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    emptyMessage: String? = null,
    error: String? = null,
) {
    val copy = dataStateCopy(scenario, subject, emptyTitle, emptyAction, emptyMessage, error)
    PtuCard(modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        EmptyState(
            title = copy.title,
            message = copy.message,
            actionLabel = copy.actionLabel,
            onAction = onAction,
            icon = iconFor(copy.icon),
        )
    }
}
