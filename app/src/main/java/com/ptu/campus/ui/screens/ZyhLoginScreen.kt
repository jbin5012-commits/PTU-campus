package com.ptu.campus.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar

/**
 * 志愿汇登录页。
 *
 * 官方 App（`com.zhiyuanyun.zyz`）的登录是账号密码直传
 * `POST /api/volunteer/login_app.do`，服务器不校验网关签名内容，
 * 所以这里等价实现：表单字段与原 App 一致，账号可以是手机号或用户名。
 *
 * 换回来的 `token / at / zyzid` 写进 [com.ptu.campus.net.ZyhSessionStore] 独立
 * SharedPreferences，不进 AppData、不进导出备份。
 */
@Composable
fun ZyhLoginScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var account by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(title = "登录志愿汇", onBack = onBack)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.lg)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            Text(
                "用志愿汇账号登录，只读取志愿服务时长、荣誉时数与活动时数，不会改动任何数据。",
                fontSize = t.type.body,
                color = p.textDim,
                lineHeight = 21.sp,
            )

            PtuCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.md)) {
                    OutlinedTextField(
                        value = account,
                        onValueChange = { account = it.trim(); error = "" },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("手机号 / 账号", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Outlined.AccountCircle, null, Modifier.size(18.dp)) },
                        isError = error.isNotBlank(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        enabled = !vm.zyhLoginBusy,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; error = "" },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("志愿汇密码", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp)) },
                        isError = error.isNotBlank(),
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            TextButton(onClick = { showPassword = !showPassword }) {
                                Text(if (showPassword) "隐藏" else "显示", fontSize = 11.sp)
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !vm.zyhLoginBusy,
                    )

                    if (error.isNotBlank()) {
                        Text(error, fontSize = t.type.caption, color = p.danger, lineHeight = 18.sp)
                    }

                    GlassButton(
                        text = if (vm.zyhLoginBusy) "登录中…" else "登录",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !vm.zyhLoginBusy,
                        onClick = {
                            vm.loginZyh(account, password) { msg ->
                                if (msg == null) onDone() else error = msg
                            }
                        },
                        height = 48.dp,
                    )

                    if (vm.zyhLoginBusy) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = p.accent,
                            )
                            Spacer(Modifier.size(t.spacing.sm))
                            Text("正在校验账号", fontSize = t.type.caption, color = p.textDim)
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = t.spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = p.textDim)
                Text(
                    "志愿汇同一时间只允许一个设备在线：本机登录后，手机上的志愿汇 App 会被挤下线；反过来在 App 里再次登录，这里也会失效并提示重新登录。",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    lineHeight = 18.sp,
                )
            }

            Spacer(Modifier.height(t.spacing.xl))
        }
    }
}
