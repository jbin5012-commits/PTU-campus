# 接口逆向工具箱

目标：把「登录 → 拿 token/cookie → 拉数据」这条链路从官方 App / 网页里挖出来，给莆院助手直接调用。

## 工具

| 文件 | 用途 |
|---|---|
| `pull_apk.ps1` | 从已连 adb 的手机按包名拉出 base + split APK |
| `decompile.ps1` | jadx 反编译到 `out\jadx` |
| `wanxiao_h5_client.py` | 完美校园智能水电 **H5** 网关：45 命令清单、SWAE AES 请求/解密、错误通道保护；说明见 [wanxiao-h5-api.md](../../docs/wanxiao-h5-api.md) |
| `wanxiao_qr_native.py`、`wanxiao_qr_live.py` | 完美校园动态码：已验证的纯 Python TOTP/串号掩码/零售 MAC；已登录真机的只读取料桥；`--deliver android` 经签名权限把已验证材料注入自研 App 内存，不写盘；App 已接通本地 QR/全屏/自动刷新。说明与边界见 [wanxiao-qr-native.md](../../docs/wanxiao-qr-native.md) |
| `find_endpoints.ps1` | 扫反编译产物，抽 URL 与 appkey/secret 候选 |
| `frida_run.ps1` | 启动/附着目标进程并挂 Frida 脚本，日志落 `out\frida.log` |
| `hook_http.js` | OkHttp3 / HttpURLConnection / WebView：打印请求方法、URL、头、体、响应码与响应体 |
| `hook_sign.js` | MessageDigest / Mac / Cipher / Base64 / sign 类：打印签名原文与输出 |
| `hook_webview.js` | WebView loadUrl / postUrl / evaluateJavascript / JS Bridge / Cookie |
| `dump_classes.js` | 按关键字枚举已加载类与方法签名 |
| `mitm_capture.py` + `analyze_flows.py` | mitmproxy 全量落 jsonl → 按 host+path 归类，标出登录/数据接口与鉴权头 |

## 步骤（四类目标同一套打法）

### 0. 准备设备
```powershell
adb devices
# root 机或模拟器装 frida-server 并启动（与 frida 版本对齐）
frida-ps -U | Select-String -Pattern '完美|学习通|超星|教师|perfect|chaoxing|newcapec'
```

### 1. 拿包 + 静态分析
```powershell
# 完美校园
.\tools\reverse\pull_apk.ps1 -Package com.newcapec.mobile.ncp
.\tools\reverse\decompile.ps1 -Apk .\tools\reverse\out\apk\base.apk
.\tools\reverse\find_endpoints.ps1 -SrcDir .\tools\reverse\out\jadx\sources
# 学习通
.\tools\reverse\pull_apk.ps1 -Package com.chaoxing.mobile -OutDir .\tools\reverse\out\apk_cx
.\tools\reverse\decompile.ps1 -Apk .\tools\reverse\out\apk_cx\base.apk -OutDir .\tools\reverse\out\jadx_cx
.\tools\reverse\find_endpoints.ps1 -SrcDir .\tools\reverse\out\jadx_cx\sources -OutFile .\tools\reverse\out\endpoints_cx.txt
```
`endpoints.txt` 里重点看带 `login / passport / token / sign / jw` 的 URL 与 `appkey / secret / aes key`。

### 2. 动态抓包（不走代理的 App 用 Frida）
```powershell
# 完美校园，请求+响应
.\tools\reverse\frida_run.ps1 -Package com.newcapec.mobile.ncp -Script .\tools\reverse\hook_http.js -Spawn -OutLog .\tools\reverse\out\wanxiao_http.log
# 学习通
.\tools\reverse\frida_run.ps1 -Package com.chaoxing.mobile -Script .\tools\reverse\hook_http.js -Spawn -OutLog .\tools\reverse\out\cx_http.log
# 签名/加密
.\tools\reverse\frida_run.ps1 -Package com.chaoxing.mobile -Script .\tools\reverse\hook_sign.js -Spawn -OutLog .\tools\reverse\out\cx_sign.log
# 类枚举
.\tools\reverse\frida_run.ps1 -Package com.newcapec.mobile.ncp -Script .\tools\reverse\dump_classes.js -Spawn -OutLog .\tools\reverse\out\wanxiao_cls.log
```
在手机上手动登录一次、进「作业 / 水单 / 热水 / 教务」各刷一遍，日志里 `[REQ]` `[RESP]` `[SIGN]` 就是整条链路。

### 3. 走代理的（学习通 H5、教务网页、校园网认证）
```powershell
mitmdump -s .\tools\reverse\mitm_capture.py -p 8080 --set out=.\tools\reverse\out\flows.jsonl
# 手机 Wi-Fi 代理指向本机:8080，装 mitmproxy 证书后操作页面
python .\tools\reverse\analyze_flows.py .\tools\reverse\out\flows.jsonl --out .\tools\reverse\out\api_map.txt
```

### 4. 把链路写回 App
认准三样东西就能做接口登录：
1. 登录接口：URL、方法、必填字段、密码加密方式（明文 / MD5 / RSA / AES，`hook_sign.js` 里看原文）；
2. token/cookie 的存放位置与刷新接口（响应头 `Set-Cookie`、body `token`、`Authorization`）；
3. 数据接口：带 token 的 GET/POST 参数与分页。

写进 `app/src/main/java/com/ptu/campus/util/ReverseApis.kt` 后接进 `AppViewModel`，页面不再走 WebView。

## 结果判断
- `hook_http.js` 只有 `[REQ]` 没 `[RESP]`：钩错了客户端类，看 `dump_classes.js` 里的 `okhttp3.RealCall`/`HttpURLConnection` 实现类名再补钩。
- 有登录响应但后续 401：token 在响应头或自定义 header，`analyze_flows.py` 末尾的 auth headers 段会列出来。
- 请求体是密文：`hook_sign.js` 里 `[CIPHER]` 的入参与出参对比，`[MD]` 的原文就是签名字符串拼接顺序。

## 加固包处理（base.apk(3).1 / base.apk(4).1 实测）

- 完美校园 5.8.36（com.newcapec.mobile.ncp）：360 加固，ssets/libjiagu_vip_*.so；dex 字符串表 627 条全是壳
- 学习通 7.0.6（com.chaoxing.mobile）：梆梆加固，libDexHelper.so；classes.dex 119MB 只有 356 条字符串
- x86_64 模拟器两个包都在 native 层 SIGSEGV，挂不挂 frida 都崩 → 用 arm64 真机

新增脚本：
- scan_apk.py：zip 内 dex/resources 直接正则扫 URL / 域名 / 密钥候选 / API 路径
- dex_strings.py：解析 dex string_ids，按正则抽字符串
- dex_dir_scan.py：扫 rida-dexdump 吐出的 dex 目录，抽 URL / 域名 / 密钥 / 登录路径
- dexinfo.py：打印每个 dex 的大小与字符串表数量，判断是否加密

真机命令与结论见 out\report.md。
