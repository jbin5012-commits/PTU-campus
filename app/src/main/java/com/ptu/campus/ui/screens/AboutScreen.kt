package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.ptu.campus.BuildConfig
import com.ptu.campus.remote.ServiceLinks
import com.ptu.campus.remote.rememberServiceUrl
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.OfficialLinkButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel

@Composable
fun AboutScreen(
    @Suppress("UNUSED_PARAMETER") vm: Any,
    onBack: () -> Unit,
    onOpenLicenses: () -> Unit = {},
    onOpenAuthor: () -> Unit = {},
    onOpenSponsor: () -> Unit = {},
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    // 两个官方入口的地址来自远程配置（service_links），非法/缺失时回退包内默认；
    // 配置在冷启动网络拉取完成后发布新状态，这一页当前帧就会换地址，不需要重进。
    val smartCampusUrl = rememberServiceUrl(ServiceLinks.SMART_CAMPUS)
    val officialSiteUrl = rememberServiceUrl(ServiceLinks.OFFICIAL_SITE)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "关于",
            eyebrow = "ABOUT PTU CAMPUS",
            subtitle = "校园服务入口与数据来源说明",
            modifier = Modifier.statusBarsPadding(),
            onBack = onBack,
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.xl)) {
                Text("PTU Campus", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "莆田学院校园一站式工具 · ${BuildConfig.VERSION_NAME}",
                    fontSize = t.type.caption,
                    color = p.textDim,
                )
                Spacer(Modifier.height(t.spacing.md))
                Text(
                    "课表、作业、考试、空教室、快递、校园网、身份码、热水与水单，一个 App 收齐。支持四套界面风格与明暗模式，数据仍来自你主动接入的官方服务。",
                    fontSize = t.type.body,
                    color = p.textDim,
                    lineHeight = 24.sp,
                )
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("数据来源与接入状态")
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                Text(
                    "· 课表 / 作业 / 考试：课表支持正方教务、学习通与实验平台三来源导入（实验平台为导出内容，不含自动预约）；作业、考试登录学习通或教务读取，也可粘贴智慧树导出内容进入统一待办；空教室需登录教务系统\n" +
                        "· 校园网：使用学校网络下发的认证地址，自动解析并提交认证表单，也可在应用内打开认证页\n" +
                        "· 完美校园热水、水单、充值：登录完美校园后在官方 App / 官网查看，官方数据接口需新开普授权\n" +
                        "· 快递 / 取件码：手动录入单号或走各平台官方 App / 网页一键跳转\n" +
                        "· 身份码 / 付款码：由莆田学院官方授权校码 / 支付平台签发，未授权前不展示条码",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    lineHeight = 21.sp,
                )
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("莆田学院")
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                Text("紫霄校区：福建省莆田市荔城区西天尾镇紫霄东路2121号", fontSize = t.type.caption, color = p.textDim, lineHeight = 20.sp)
                Spacer(Modifier.height(t.spacing.sm))
                Text("学园校区：福建省莆田市城厢区学园中街1133号", fontSize = t.type.caption, color = p.textDim, lineHeight = 20.sp)
                Spacer(Modifier.height(t.spacing.sm))
                Text("校长办公室：0594-2671122", fontSize = t.type.caption, color = p.textDim)
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("官方入口")
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                Text("智慧校园服务平台", fontSize = t.type.body, color = p.text, fontWeight = FontWeight.Medium)
                Text(smartCampusUrl.orEmpty(), fontSize = t.type.caption, color = p.textDim, maxLines = 2)
                Spacer(Modifier.height(t.spacing.sm))
                if (smartCampusUrl != null) OfficialLinkButton("打开智慧校园服务平台", smartCampusUrl)
                Spacer(Modifier.height(t.spacing.lg))
                Text("学校官网", fontSize = t.type.body, color = p.text, fontWeight = FontWeight.Medium)
                Text(officialSiteUrl.orEmpty(), fontSize = t.type.caption, color = p.textDim, maxLines = 2)
                Spacer(Modifier.height(t.spacing.sm))
                if (officialSiteUrl != null) OfficialLinkButton("打开莆田学院官网", officialSiteUrl)
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("开源许可")
            PtuCard(Modifier.fillMaxWidth(), onClick = onOpenLicenses, padding = PaddingValues(t.spacing.lg)) {
                Text("字体与开源许可", fontSize = t.type.body, color = p.text, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "本应用不再内置第三方字体（v1.7.0 起移除全部随包字体），界面默认跟随系统字体；需要其它字体可自行导入，授权由你自行确认。点此查看许可说明。",
                    fontSize = t.type.caption, color = p.textDim, lineHeight = 20.sp,
                )
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("作者与支持")
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                PtuListRow(
                    title = "关于作者",
                    subtitle = "作者简介、项目地址与 QQ 交流群",
                    leadingIcon = Icons.Outlined.Person,
                    onClick = onOpenAuthor,
                )
                GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                PtuListRow(
                    title = "赞助作者",
                    subtitle = "赞助完全自愿，不解锁任何功能",
                    leadingIcon = Icons.Outlined.FavoriteBorder,
                    onClick = onOpenSponsor,
                )
            }

            Spacer(Modifier.height(t.spacing.lg))
            DemoNote("课表、作业、考试与饮水数据均来自你登录的官方系统；未登录时页面不显示预置个人数据。")
        }
    }
}
