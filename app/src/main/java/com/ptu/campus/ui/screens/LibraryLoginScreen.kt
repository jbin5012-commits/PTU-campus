package com.ptu.campus.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.net.CasLogin
import com.ptu.campus.net.LibtopClient
import com.ptu.campus.net.LibtopResult
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 图书馆登录页：原生表单，不用内置浏览器。
 *
 * 用户在应用内直接输入智慧莆院学号与密码，拖动滑块完成拼图验证，应用按官网同一条链路
 * 提交（[CasLogin]）→ 拿回跳地址里的 ticket → 调图书馆 `/auth/login/code` 换 Bearer 会话。
 * 账号密码只在内存里过一遍就发走，不落盘；保存的只有换来的会话令牌（Keystore 加密）。
 */
@Composable
fun LibraryLoginScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val scope = rememberCoroutineScope()
    val cas = remember { CasLogin() }

    var user by remember { mutableStateOf("") }
    var pwd by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var captcha by remember { mutableStateOf<CasLogin.Captcha?>(null) }
    var dx by remember { mutableStateOf(0f) }
    var loadingCaptcha by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("输入学号与密码，拖动滑块对齐缺口后登录") }
    var failed by remember { mutableStateOf(false) }

    fun loadCaptcha() {
        if (loadingCaptcha) return
        loadingCaptcha = true
        failed = false
        status = "正在获取滑块验证码…"
        scope.launch {
            val c = withContext(Dispatchers.IO) { cas.fetchCaptcha() }
            loadingCaptcha = false
            captcha = c
            dx = 0f
            if (c == null) {
                failed = true
                status = "获取滑块验证码失败，请检查网络后点「换一张」"
            } else {
                status = "拖动滑块让拼图对齐缺口，然后点「登录」"
            }
        }
    }

    fun autoAlign() {
        val c = captcha ?: return
        status = "正在自动对齐…"
        scope.launch {
            dx = withContext(Dispatchers.Default) { cas.autoOffset(c) }.toFloat()
            status = "已按缺口自动对齐，可直接点「登录」；不准就手动拖"
        }
    }

    fun submit() {
        if (busy) return
        val u = user.trim()
        if (u.isEmpty() || pwd.isEmpty()) {
            failed = true
            status = "请先填写学号与密码"
            return
        }
        val c = captcha
        if (c == null) {
            failed = true
            status = "验证码还没取到，请点「换一张」"
            return
        }
        busy = true
        failed = false
        status = "正在校验滑块…"
        scope.launch {
            val x = dx.roundToInt().coerceIn(0, c.maxDx)
            val verification = withContext(Dispatchers.IO) { cas.verify(c, x) }
            if (verification == null) {
                busy = false
                failed = true
                status = "滑块没对齐，已换一张，请重试"
                loadCaptcha()
                return@launch
            }
            status = "正在登录智慧莆院…"
            val out = withContext(Dispatchers.IO) { cas.login(u, pwd, verification) }
            when (out) {
                is CasLogin.Outcome.Err -> {
                    busy = false
                    failed = true
                    status = out.message
                    if (out.captchaRejected) loadCaptcha()
                }
                is CasLogin.Outcome.Ok -> {
                    status = "登录成功，正在换取图书馆会话…"
                    val ticket = withContext(Dispatchers.IO) { cas.resolveTicket(out.redirectUrl) }
                    if (ticket == null) {
                        busy = false
                        failed = true
                        status = "统一认证通过，但没拿到回跳票据。请重试，或确认账号有图书馆权限。"
                        return@launch
                    }
                    val r = withContext(Dispatchers.IO) { LibtopClient().exchangeTicket(ticket) }
                    when (r) {
                        is LibtopResult.Err -> {
                            busy = false
                            failed = true
                            status = "换图书馆会话失败：${r.message}"
                        }
                        is LibtopResult.Ok -> {
                            // 换票返回的是完整会话（token + 用户身份 + 权限），整份交给控制器落盘：
                            // 只传 token 的话，后续 /auth/info 一抖动，这次的登录成果就白丢了。
                            val err = vm.library.adoptToken(r.value.token, known = r.value)
                            busy = false
                            if (err.isEmpty()) {
                                vm.note("图书馆登录成功")
                                onBack()
                            } else {
                                failed = true
                                status = "登录校验失败：$err"
                            }
                        }
                    }
                }
            }
        }
    }

    // 进页面就取一张验证码，省一次点击。
    LaunchedEffect(Unit) { loadCaptcha() }

    Column(Modifier.fillMaxSize().background(p.bg).verticalScroll(rememberScrollState())) {
        TopBar("图书馆登录", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            PtuCard(Modifier.fillMaxWidth()) {
                Text("用智慧莆院账号登录图书馆", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "学号与密码只用于向学校统一认证提交，不保存在本机；登录后只保存换来的图书馆会话令牌。",
                    fontSize = 12.sp, color = p.textDim, lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = user, onValueChange = { user = it }, singleLine = true,
                label = { Text("学号（智慧莆院账号）", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                enabled = !busy,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = pwd, onValueChange = { pwd = it }, singleLine = true,
                label = { Text("智慧莆院密码", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton(onClick = { showPwd = !showPwd }) { Text(if (showPwd) "隐藏" else "显示", fontSize = 11.sp) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                enabled = !busy,
            )

            Spacer(Modifier.height(14.dp))
            val c = captcha
            if (c != null) {
                CaptchaBox(c, dx) { dx = it }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("x = ${dx.roundToInt()} / ${c.maxDx}", fontSize = 11.sp, color = p.textDim, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (!busy) autoAlign() }, enabled = !busy) {
                        Text("自动对齐", fontSize = 12.sp, color = p.accent)
                    }
                    TextButton(onClick = { if (!busy) loadCaptcha() }, enabled = !busy) {
                        Text("换一张", fontSize = 12.sp, color = p.accent)
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().height(155.dp).clip(RoundedCornerShape(10.dp)).background(p.surfaceAlt)
                        .clickable(enabled = !loadingCaptcha) { loadCaptcha() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (loadingCaptcha) "正在获取验证码…" else "点这里获取滑块验证码", fontSize = 12.sp, color = p.textDim)
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { submit() }, enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) {
                Text(if (busy) "处理中…" else "登录", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Text(status, fontSize = 12.sp, color = if (failed) p.danger else p.textDim, lineHeight = 17.sp)
            Spacer(Modifier.height(14.dp))
            Text(
                "说明：滑块验证码与官网一致，先自动算缺口位置，也可以手动拖动滑杆对齐。\n" +
                    "如果学校要求短信二次验证，登录会返回相应提示，请先在智慧莆院官网完成一次绑定。",
                fontSize = 10.sp, color = p.textDim, lineHeight = 15.sp,
            )
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

/** 滑块图：底图 + 可横向移动的拼图块，按容器宽度等比缩放。 */
@Composable
private fun CaptchaBox(c: CasLogin.Captcha, dx: Float, onDrag: (Float) -> Unit) {
    val p = PtuTheme.palette
    val density = LocalDensity.current
    val bgW = c.background.width.coerceAtLeast(1)
    val bgH = c.background.height.coerceAtLeast(1)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = with(density) { maxWidth.toPx() } / bgW
        val h = with(density) { (bgH * scale).toDp() }
        Box(
            Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFE5E7EB)),
        ) {
            Image(
                bitmap = c.background.asImageBitmap(), contentDescription = "验证码底图",
                contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize(),
            )
            Image(
                bitmap = c.jigsaw.asImageBitmap(), contentDescription = "拼图块",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .offset { IntOffset((dx * scale).roundToInt(), 0) }
                    .width(with(density) { (c.jigsaw.width * scale).toDp() })
                    .height(h)
                    // 拼图块自身是浅色半透明，落在浅色底图上几乎看不见，加一圈细边让位置始终可辨。
                    .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(3.dp)),
            )
        }
        Slider(
            value = dx.coerceIn(0f, c.maxDx.toFloat()),
            onValueChange = onDrag,
            valueRange = 0f..c.maxDx.toFloat().coerceAtLeast(1f),
            modifier = Modifier.padding(top = h).fillMaxWidth(),
            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent),
        )
    }
}
