# 完美校园虚拟卡 TSM：纯 HTTP 取料

## 已跑通的链路

[wanxiao_tsm_provision.py](../tools/reverse/wanxiao_tsm_provision.py) 用纯 Python
标准库实现了官方虚拟卡页在后台发出的两次 TSM 请求。2026-12-18 的实测中，
它以一份此前从已登录官方 App 抓到的会话资料完成了：

1. `TSM01008 / GetFingerInfo`：服务器返回当前账号的校园卡四字节串号 `SCARDSNR`；
2. `getNewCapecKey`：服务器返回新的 `d`、`e` 两把十六进制密钥，以及 `t2`、`t3`、`time`、`version`。

这次请求在新进程中只用 `urllib.request` 发起，没有在本次调用中运行 Frida、加载
native 库或调用官方缓存；服务器返回了新的 4 字节串号、16 字节 `d`、16 字节 `e`，
`t3=3.0`、`t2=24`，16 位服务器时间与版本字段也都通过了解析校验。密钥和串号仅在
内存中使用，没有写进文档或测试。

随后将服务器返回的 `d/e`、串号和 `t3` 交给已经复原的
[原生动态码算法](wanxiao-qr-native.md)，即可在本地计算并自动刷新动态码。算法此前
已用 13 组原生函数调用和真实账户抓到的两次官方桥接输出逐字段交叉验证，不是拟合
静态测试码。

## 请求结构

两个请求都是紧凑 UTF-8 JSON，发往：

```text
POST https://vmcard.17wanxiao.com/tsm_iface/app_service.action
Accept: application/json
Content-Type: application/json; charset=utf-8
User-Agent: Android client
```

外层公共字段如下。实际课程/校园账户的值不得写入仓库：

| 字段 | 含义 |
| --- | --- |
| `sessionId` | 官方登录后得到的短期会话 |
| `imei`、`msisdn`、`mobileModel`、`os`、`partner` | 官方 App 使用的设备/用户资料 |
| `customerCode`、`appVersion` | 当前观察版本中的平台参数 |

### 第一步：取串号

外层加入 `asn`（十进制卡号）、`customerid`、`deviceid`、`command="TSM01008"`、
`service="GetFingerInfo"`。其中：

```text
deviceid = "02" + customerCode + customerid + imei
data = 紧凑 JSON 文本: {"asn":"16位大写十六进制卡号","customerid":"...","deviceid":"..."}
```

成功响应外层有 `resultCode=0`，`data` 是 JSON 文本或对象，内部 `RESULT="100"`，
`BODY.SCARDSNR` 是 8 位十六进制文本，转成恰好 4 字节的串号。

### 第二步：取密钥

仍带同一会话及公共字段，加入 `command="getNewCapecKey"` 和
`cardsnr="8位大写十六进制串号"`。成功响应的 `d`、`e` 各解码成 16 字节；
`time` 为上海时区 `yyyyMMddHHmmssCC` 格式的 16 位字符串（最后两位是百分之一秒），
`t3` 是本次生成所需的浮点分钟窗口，`t2` 与 `version` 一并保留。

## 使用

准备一个权限受限、绝不提交到仓库的私有 JSON 配置，字段与
`TsmProfile` 对应：`session_id`、`asn`、`customer_id`、`imei`、`msisdn`，
以及可选的版本/机型字段。示例只列字段名，不含真实值：

```powershell
python tools\reverse\wanxiao_tsm_provision.py --profile C:\private\wanxiao-profile.json
```

脚本一次完成取串号、取新密钥、校时、生成动态码；终端只打印动态码和当前窗口。
`--now-ms` 可在离线核对时指定本地计算时间。导入模块时可使用
`TsmProfile`、`TsmProvisionClient.provision()`、`estimate_clock_offset_ms()` 和
`wanxiao_qr_native.generate_totp()`，错误和对象 `repr` 已脱敏。

## 验证边界

- **已验证**：纯 HTTP 能在新进程内对真实服务器完成两次请求并取回新的真实密钥与串号；
  纯 Python/Kotlin 算法能用真实材料复现官方原生输出；手机时钟偏差可依据响应时间粗估。
- **独立登录已实机验证**：`tools/reverse/wanxiao_independent_login.py` 按原生 H5
  会话交换、RSA 公钥上交、3DES 请求和短信验证接口登录，没有 Frida、root 注入或官方
  App 的登录态参与。一次成功响应只会出现一次，因此程序在输出脱敏摘要之前，把完整
  解密 `user` 写入权限受限的私有目录；验证码与 session 不写入文档或仓库。
- **取料也已实机验证**：真实独立登录响应中的账号字段可映射成 TSM 档案，随后在全新
  Python 进程中纯 HTTP 完成取串号、取密钥、校时和出码。之前的桥接/live trace 入口
  在新会话上返回 `bad_session`，已由原生登录路径替代；这不影响算法的离线复现。
- Android 端新增 `WanxiaoTsmClient.kt`，保存同样字段和解析/校时契约，尚无 UI 接线。
  还缺把新的 H5 `LoginResult.user` 自动映射到档案、在自研 App 内直接完成登录并调用
  `WanxiaoLocalCodeStore.ingestHex`。仍需实测后续换会话、密钥窗口过期/DES3 口令续期、
  长时间刷新以及真实校园终端对本地码的接受情况；当前没有做消费测试。
- TSM 取料与水电 H5 协议是两条独立链路。自研前端可以持有两条链路的客户端，
  但不得把水电 H5 token 当作 TSM `sessionId`，也不要把校园卡密钥写进日志或配置。

## 回归测试

`tools/reverse/test_wanxiao_tsm_provision.py` 使用合成资料覆盖两次请求的字段、
响应解析、与原生算法合成向量的联调、时间解析、业务失败、脱敏、传输错误和输入
校验。完整离线测试命令：

```powershell
$env:PYTHONPATH = (Resolve-Path 'tools\reverse').Path
python -m unittest discover -s tools\reverse -p 'test_wanxiao_*.py' -v
```

## 2026-12-19：补卡同步接口与当前独立取料边界

独立短信会话过期后，`GetFingerInfo` 实测返回 `800122006`（请重新登录）。
为补齐官方右上角「同步信息」对应的链路，重新从运行时 DEX 核对
`NetHceDataUtils.updateVCardInfoNew`：

1. 构造 `UpdateVCardInfoReq(customerCode, sessionId, deviceid)`，其中
   `deviceid = "02" + customerCode + customerid + imei`；
2. 补上 `msisdn`、`appVersion`、`iccid`、`imei`，序列化时包含 FastJSON
   会输出的原始类型 `partner=0` 和 `command="updateVCardInfo"`；
3. 成功后从响应取得 `asn`、`customerCode`、`scardsnr`、`outid`。这些字段
   可能更新缓存，因此下一步强制用新返回的串号调 `getNewCapecKey`，不要复用
   同步前的指纹。

客户端新增 `TsmProvisionClient.sync_card() -> TsmCardSync`；其 `repr` 不包含
账号、串号、会话或 `outid`。命令行加 `--sync-card` 后按“同步 → 强制取新密钥
→ 生成动态码”执行。合成回归覆盖了请求字段、包装/直接响应、错误码、坏串号
和坏账号字段；当前该工具与原生算法共 21 项单测通过。

**当时的阻塞（已由下一节的最终复测解除）**：用过期独立会话实际请求 `updateVCardInfo` 得到
`800100001（暂时无法提供服务，-9999）`，还不能区分是会话过期、服务风控还是
请求中的可选设备字段（例如 ICCID）不匹配，不能把 HTTP 结构还原写成实网成功。
随后重新发送短信返回“聚合验证码发送成功”，但手机短信收件箱在约 56 秒内没有
新消息，自动读取无法完成重登，所以本轮没有取得新的有效独立会话。需要新鲜验证码
完成重登后重新抓取成功响应，再验证「同步 → 取密钥 → 原生出码」。官方 App 已恢复
登录但未绑定校园卡；对它进行只读 Frida 注入后进程会退出，因此实时 hook 不是稳定
的取会话方案。此前关于独立取料“已实机验证”的表述不能替代这次重新登录后的
端到端复测。

## 2026-12-19 最终复测：独立续期、校时、投递与自动换码

前面的“仍需官方 App 登录态”只描述早期桥接阶段。最终链路已改为独立短信登录 +
纯 HTTP TSM，不再读取官方缓存、不附加 Frida、不要求官方 App 进程存活。

### 运行方式

两个脚本都把登录态、设备档案和新材料放在权限受限的私有目录，默认
`~/.wanxiao-private`；仓库、终端标准输出和 App 日志均不包含真实密钥或会话。

```powershell
# 1. 仅独立会话过期/被服务端注销时：重新完成短信登录并写回独立会话。
python tools\reverse\wanxiao_independent_login.py --send

# 2. 向当前独立账号续期真实材料，自动校时并交给自研 App 的仅内存接收器。
python tools\reverse\wanxiao_independent_provision.py --deliver --clock-samples 7
```

`wanxiao_independent_login.py --send` 从本机测试手机的短信收件箱读取本次验证码，
独立向完美校园 H5 接口登录；它不读取官方 App 缓存。登录成功会保存完整 `user`，
供私有档案使用。实际成功的新档案位于 `~/.wanxiao-private/independent_tsm_profile.private.json`，
其 `session_id` 必须与 `independent_login_session.private.json` 中的当前会话一致。

`wanxiao_independent_provision.py` 每次都按以下顺序向 TSM 服务端发起真实请求：

1. `GetFingerInfo`：读取当前卡指纹；
2. `updateVCardInfo`（`TsmProvisionClient.sync_card()`）：同步/绑定校园卡，并取服务端
   返回到新 `snr`，不能拿旧指纹继续取密钥；
3. `getNewCapecKey`：用同步返回的新 `snr` 取得 `d`、`e`、`t3`、`t2`、`time`、`version`。

脚本把 TSM 响应里的 `time`（百分之一秒，上取整到毫秒）加上网络往返一半的补偿，
减去本地接收时刻，得到 `desktop_offset_ms`（服务器减桌面）。随后用手机 `date +%s%3N`
多点采样的中位数估计 `phone_minus_desktop_ms`，把同一时刻换到手机时间轴：

```text
timeDiff_ms = estimate_clock_offset_ms(material, desktop_receive_ms + phone_minus_desktop_ms, rtt_ms)
            = desktop_offset_ms - phone_minus_desktop_ms
```

该 `timeDiff_ms` 是给 Android 的 `nowMs + timeDiff_ms` 使用的“服务器减手机”偏移。
不能把桌面的 `desktop_offset_ms` 直接交给已对过时的手机；实测两者相差约 1.39 秒。
手机与桌面的绝对时钟差不影响码值本身，因为 `generate_totp()` 只依赖正确服务器
时间落在哪个 180 秒窗内，而 `timeDiff` 正是将这个窗对齐到手机本地钟。

材料仅写到私有文件 `independent_provision.private.json`；`--deliver` 通过 ADB
广播交给自研包 `com.ptu.campus` 的签名权限接收器，App 只把材料保存在内存。
终端只打印阶段、`timeDiff`、RTT、时钟差和最终码值的哈希指纹，不打印密钥或完整码。

### 最终实网验证结果

- **独立短信登录成功**：此次重登拿到完整 `user` 与新的独立 `session`；此前过期的
  独立会话已不可用，所以旧档案与新会话的会话绑定校验会先拒绝，避免误用。
- **独立 TSM 取料成功**：新会话实测完成 `updateVCardInfo`，并以它返回的新串号成功
  `getNewCapecKey`。不再出现旧会话的 `110001（卡信息异常，请同步）` 或
  `800122006（请重新登录）`；旧同步失败只属于过期会话阶段。
- **关闭官方 App 后仍能续期**：实跑 `am force-stop com.newcapec.mobile.ncp` 后检查
  `pidof` 为空，自研 App `com.ptu.campus` 仍在前台。随后独立供料命令再次成功下发
  新密钥（见下），结束后官方进程仍为空。取料程序只用 urllib 访问 TSM 服务端
  和 ADB 读取手机时钟/投递材料，不附加官方进程、不导入其原生库、不读它的缓存。
- **实网参数样本（最终一次）**：`TSM RTT=345 ms`，手机比桌面快 `1386 ms`，
  `desktop_offset_ms=-739 ms`，校准得到 `timeDiff_ms=-2125 ms`，`t3=3.0`（180 秒窗）。
- **手机端与独立取料逐值交叉验证**：把这次 TSM 新材料通过广播投递给自研 App，
  屏幕每秒刷新出的 26 位 `cToken`（不把真实码值抄入文档）可在 Python 纯算法中
  用同一份新材料、同一 `timeDiff` 唯一反查到对应秒窗与完全相同的码值；之后跨过
  下一个 180 秒边界再次读取屏幕，码值已经变化，仍与这份独立材料离线重算的唯一匹配。
  证明“独立取料 → 校时 → 内存投递 → 自研 App 自动换码”已端到端打通。
  实际收款端/闸机是否接受自研生成码仍未经终端测试，不能写成已消费成功。

重新构建并安装更新文案后的最终冷启动复测（00:23–00:24）：安装新版 APK 后，应用
首次打开显示“待供料”，说明材料确实未落盘；官方 App 进程仍为空时，再次运行
`wanxiao_independent_provision.py --deliver --clock-samples 7` 成功，实网样本为
`TSM RTT=360 ms`、手机比桌面快 `1386 ms`、`timeDiff_ms=-1877 ms`、`t3=3.0`。
投递后首次截屏为 `167/180` 秒（剩余 13 秒）；跨窗后重新读取 UI 为
`2/180` 秒（剩余 178 秒），26 位码值已经更换，并与同一份独立材料的 Python
离线重算唯一逐值匹配。实网投递结束后再次检查官方 App PID 仍为空。新版界面与
空载说明均已改为“独立短信会话、TSM 续期、电脑伴侣客户端触发”，不再称材料来自
已注入的官方密钥。新增续期模块 10 项、TSM 模块 9 项、原生算法 12 项、独立登录
4 项，共 35 项单元测试全部通过。

### 已迁移进 APK：不连电脑、不需要官方 App 的独立闭环

上面的桌面伴侣流程是打通协议时的验证手段。协议稳定后，登录、TSM 取料、校时、
投递与换码已经整体移植进自研 App（`com.ptu.campus`），手机单独即可完成续期：

| 环节 | 位置 |
| --- | --- |
| 短信登录（H5 `campusSign` + RSA/3DES） | `app/src/main/java/com/ptu/campus/wanxiao/qr/WanxiaoIndependentAuth.kt` |
| 账号 → TSM 档案映射（`bindEcardInfo`/`ecardCustomerid`） | 同上 + `WanxiaoAutonomousAccount.kt` |
| TSM `GetFingerInfo` / `updateVCardInfo` / `getNewCapecKey` | `app/src/main/java/com/ptu/campus/wanxiao/qr/WanxiaoTsmClient.kt` |
| 校时、续期调度与失败退避 | `app/src/main/java/com/ptu/campus/wanxiao/qr/WanxiaoAutoManager.kt` |
| 前台服务（15 分钟一轮） | `app/src/main/java/com/ptu/campus/wanxiao/qr/WanxiaoAutoService.kt` |
| 仅内存材料 + 每秒重算 | `WanxiaoLocalCodeStore.kt`、`WanxiaoQrTotp.kt`、`ui/screens/WanxiaoLocalCodeCard.kt` |

会话与档案用 Android Keystore 加密后落盘（用于重登后免验证码续期），动态码密钥
（`d`/`e`/串号）只驻留内存，不写盘、不写日志、不上传。

实机验证（2026-12-19，官方 App 进程未运行）：

- 在自研 App 内填手机号 → 点「获取验证码」→ 填短信码 → 「登录并获取本机材料」，
  独立账号卡显示「独立通道运行中 · 上次续期 hh:mm:ss」，自动续期开关默认开启。
- 同一屏的本机动态码立即出现二维码与 26 位码值，`LIVE` 倒计时每秒递减；跨过
  180 秒边界后码值自动更换。
- `dumpsys activity services com.ptu.campus` 可见 `WanxiaoAutoService` 处于
  `isForeground=true`、`stopIfKilled=false`，即前台服务真实常驻。
- 把界面读到的 26 位码值交给 `tools/reverse/wanxiao_qr_native.py` 的
  `generate_totp()`，用同一份独立材料在设备时刻附近枚举秒，唯一命中同一码值
  （`period=180`）；0.8 秒后再次读取，偏移与码值同步变化，证明屏上码就是这份
  独立材料的纯本地计算结果，而不是截图或缓存。

### 仍未做的部分（如实边界）

- 真实闸机 / 收银台是否接受自研生成的码未做终端测试，不能写成已消费成功；
  UI 仍标注「实验」。
- 服务端对同一账号的独立会话有互斥：重新短信登录会让旧独立会话失效，旧的
  桌面档案再同步会得到 `800100001 暂时无法提供服务` 或 `110001`。App 内已把
  登录与续期放在同一会话链上，跨设备混用旧档案时需重新登录。
- 官方改版（登录签名、TSM 命令或原生算法变更）后需同步更新。
- 新材料只在私有文件和内存中出现；续期/改版后不要把含真实密钥的 scratch 目录提交。
