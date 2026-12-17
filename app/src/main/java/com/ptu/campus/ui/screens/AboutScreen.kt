package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.OfficialLinkButton
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar

@Composable
fun AboutScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("关于", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            PtuCard(Modifier.fillMaxWidth()) {
                Text("PTU", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text("莆田学院校园一站式工具 · 1.0.0", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(10.dp))
                Text(
                    "课表、作业、考试、空教室、快递、校园网、身份码、热水与水单，一个 App 收齐。界面风格为深色为主的原生校园工具，深浅双主题。",
                    fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                )
            }

            Spacer(Modifier.height(12.dp))
            SectionLabel("数据来源与接入状态")
            PtuCard(Modifier.fillMaxWidth()) {
                Text(
                    "· 课表 / 作业 / 考试：课表支持正方教务、学习通双来源 JSON/CSV 导入；作业登录学习通后自动读取；考试与空教室需登录教务系统\n" +
                        "· 校园网：预置认证页 http://192.168.115.8/a79.htm?wlanacname=PTXY-Core&wlanuserip=10.31.219.65，自动解析表单提交，也可在应用内打开认证页\n" +
                        "· 完美校园热水、水单、充值：登录完美校园后在官方 App / 官网查看，官方数据接口需新开普授权\n" +
                        "· 快递 / 取件码：手动录入单号或走各平台官方 App / 网页一键跳转\n" +
                        "· 身份码 / 付款码：由莆田学院官方授权校码 / 支付平台签发，未授权前不展示条码",
                    fontSize = 12.sp, color = p.textDim, lineHeight = 20.sp,
                )
            }

            Spacer(Modifier.height(12.dp))
            SectionLabel("莆田学院")
            PtuCard(Modifier.fillMaxWidth()) {
                Text("紫霄校区：福建省莆田市荔城区西天尾镇紫霄东路2121号", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(4.dp))
                Text("学园校区：福建省莆田市城厢区学园中街1133号", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(4.dp))
                Text("校长办公室：0594-2671122", fontSize = 12.sp, color = p.textDim)
            }

            Spacer(Modifier.height(12.dp))
            SectionLabel("官方入口")
            PtuCard(Modifier.fillMaxWidth()) {
                Text("智慧校园服务平台 · https://oss.ptu.edu.cn/", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(6.dp))
                OfficialLinkButton("打开智慧校园服务平台", "https://oss.ptu.edu.cn/")
                Spacer(Modifier.height(8.dp))
                Text("学校官网 · https://www.ptu.edu.cn/", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(6.dp))
                OfficialLinkButton("打开莆田学院官网", "https://www.ptu.edu.cn/")
            }

            Spacer(Modifier.height(12.dp))
            DemoNote("本应用所有课表、作业、考试、饮水数据均来自你登录的官方系统；未登录时页面不显示任何预置数据。")
        }
    }
}
