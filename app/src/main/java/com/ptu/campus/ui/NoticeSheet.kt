package com.ptu.campus.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ptu.campus.net.AnnouncementChecker

/** 更新与公告共用的轻量弹窗外壳，避免两套视觉和交互尺寸。 */
@Composable
internal fun RemoteDialogShell(
    eyebrow: String,
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
        ),
    ) {
        Surface(
            modifier = modifier.fillMaxWidth().heightIn(max = 640.dp),
            shape = RoundedCornerShape(t.radii.sheet),
            color = p.surface,
            border = BorderStroke(1.dp, p.line),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(t.spacing.xl),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (icon != null) {
                        Box(
                            Modifier.size(t.spacing.touch)
                                .background(p.accentSoft, RoundedCornerShape(t.radii.medium)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(24.dp))
                        }
                    }
                    Column(Modifier.weight(1f).padding(start = if (icon == null) 0.dp else t.spacing.md)) {
                        Text(
                            eyebrow,
                            color = p.accent,
                            fontSize = t.type.eyebrow,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            title,
                            color = p.text,
                            fontSize = t.type.title,
                            lineHeight = 31.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                subtitle,
                                color = p.textDim,
                                fontSize = t.type.caption,
                                lineHeight = 18.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(color = p.line)
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = t.spacing.xl, vertical = t.spacing.lg),
                    content = content,
                )
                HorizontalDivider(color = p.line)
                Column(
                    Modifier.fillMaxWidth().padding(t.spacing.lg),
                    content = actions,
                )
            }
        }
    }
}

@Composable
fun AnnouncementDialog(
    ann: AnnouncementChecker.Announcement,
    offline: Boolean = false,
    onKnow: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    RemoteDialogShell(
        eyebrow = "CAMPUS NOTICE",
        title = ann.title.trim().ifBlank { "校园公告" },
        subtitle = listOfNotNull(
            if (ann.force) "重要公告" else null,
            if (offline) "离线副本" else null,
        ).joinToString(" · ").ifBlank { "莆田学院 · 校园公告" },
        icon = Icons.Outlined.Campaign,
        onDismissRequest = { if (!ann.force) onKnow() },
        dismissOnBackPress = !ann.force,
        dismissOnClickOutside = !ann.force,
        content = {
            Text(
                ann.content.trim(),
                color = p.text,
                fontSize = t.type.body,
                lineHeight = 25.sp,
            )
        },
        actions = {
            GlassButton(
                text = "知道了",
                onClick = onKnow,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}
