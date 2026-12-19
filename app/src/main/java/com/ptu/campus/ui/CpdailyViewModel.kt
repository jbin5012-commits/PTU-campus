package com.ptu.campus.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ptu.campus.cpdaily.CpdailyManager
import com.ptu.campus.cpdaily.CpdailyUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 今日校园模块的 UI 薄壳：所有业务在 CpdailyManager，这里只把点击送进对应挂起点。 */
class CpdailyViewModel(app: Application) : AndroidViewModel(app) {
    val ui: StateFlow<CpdailyUiState> get() = CpdailyManager.ui

    init {
        CpdailyManager.init(app)
    }

    fun refresh() {
        viewModelScope.launch { CpdailyManager.refreshTasks() }
    }

    /** 今日校园 App 短信验证码登录（主入口）；串行保护在 Manager。 */
    fun sendSmsCode(phone: String) {
        if (ui.value.loginBusy || ui.value.smsBusy) return
        viewModelScope.launch { CpdailyManager.sendSmsCode(phone) }
    }

    fun loginBySms(phone: String, code: String) {
        if (ui.value.loginBusy || ui.value.smsBusy) return
        viewModelScope.launch { CpdailyManager.loginBySms(phone, code) }
    }

    /** 备用：统一身份认证密码 + 图形验证码。 */
    fun login(username: String, password: String, captcha: String) {
        if (ui.value.loginBusy || ui.value.smsBusy) return
        viewModelScope.launch { CpdailyManager.login(username, password, captcha) }
    }

    fun refreshCaptcha(username: String) {
        if (ui.value.loginBusy || ui.value.smsBusy) return
        viewModelScope.launch { CpdailyManager.refreshCaptcha(username) }
    }

    fun saveAccount(username: String, password: String, userId: String) {
        CpdailyManager.saveAccount(username, password, userId)
        CpdailyManager.note("账号已保存" + if (password.isBlank()) "" else "（密码已用 Keystore 加密）")
    }

    fun saveCookie(raw: String) {
        CpdailyManager.saveCookie(raw)
    }

    fun saveSettings(
        windowsText: String, pollInsideSec: Int, warmMinutes: Int, jitterMeters: Double,
        delayMinSec: Int, delayMaxSec: Int, stopAfterDone: Boolean,
    ) {
        val err = CpdailyManager.saveSettings(windowsText, pollInsideSec, warmMinutes, jitterMeters, delayMinSec, delayMaxSec, stopAfterDone)
        if (err != null) CpdailyManager.note(err)
    }

    fun setAutoEnabled(enabled: Boolean) {
        CpdailyManager.setAutoEnabled(enabled)
    }

    /** 提醒模式：发一条本地签到提醒。不登录、不请求、不提交。 */
    fun remindSignWindow() {
        CpdailyManager.remindSignWindow()
    }

    fun refreshTasks() {
        viewModelScope.launch { CpdailyManager.refreshTasks() }
    }

    fun signNow(wid: String) {
        viewModelScope.launch { CpdailyManager.manualSign(wid) }
    }

    fun addPhoto(uri: Uri) {
        viewModelScope.launch {
            val (_, msg) = withContext(Dispatchers.IO) { CpdailyManager.addPhoto(uri) }
            CpdailyManager.note(msg)
        }
    }

    fun removePhoto(name: String) {
        viewModelScope.launch {
            val (_, msg) = withContext(Dispatchers.IO) { CpdailyManager.removePhoto(name) }
            CpdailyManager.note(msg)
        }
    }

    fun note(text: String) {
        CpdailyManager.note(text)
    }
}
