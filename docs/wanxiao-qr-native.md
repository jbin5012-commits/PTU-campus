# 完美校园校园码：本地原生生成算法复原

日期：2026-12-18。对象：真机上的 `com.newcapec.mobile.ncp`，运行态 `libCapecHceCore.so` 的动态码核心。本文只记录算法与证据边界；所有示例密钥都是合成测试数据。

## 可用实现

[wanxiao_qr_native.py](../tools/reverse/wanxiao_qr_native.py) 是独立的 Python 3 程序，只需 PyCryptodome。

```powershell
python -X utf8 tools\reverse\wanxiao_qr_native.py `
  --dkey 101112131415161718191A1B1C1D1E1F `
  --ekey 202122232425262728292A2B2C2D2E2F `
  --snr 0102030405060708090A0B0C0D0E0F10 `
  --timestamp-ms 1485143131077 --diff 0.1
```

合成输入得到 `c_token=17519202920141026521037537`、`c_qr=05192029201410265210`。加 `--json` 输出全部中间量。

Python 调用：

```python
from tools.reverse.wanxiao_qr_native import generate_totp

r = generate_totp(
    d_key="101112131415161718191A1B1C1D1E1F",
    e_key="202122232425262728292A2B2C2D2E2F",
    snr="0102030405060708090A0B0C0D0E0F10",
    timestamp_ms=1485143131077,
    diff=0.1,
)
print(r.c_token, r.c_qr, r.c_number19_sort, r.i_mac)
```

`d_key`、`e_key` 各 16 字节，`snr` 至少 4 字节；参数是关键字参数，十六进制字符串、`0x`、冒号分隔或原始字节均可用于字节材料。`timestamp_ms` 必须是整数，`diff` 默认 0.1。结果 `QrTotpResult` 保留每一步中间值，可以用 `dataclasses.asdict` 转字典。

## 1. 时间与动态口令

记 `D=d_key`、`E=e_key`、`S=snr`、`T=timestamp_ms`、`diff` 为传入的小时差。

1. `period = int(float32(float32(diff) * float32(60)))`。原生用单精度运算；`0.1` 得 6 秒。`0.0` 原生流程异常，本实现拒绝非正周期。
2. `seconds = T // 1000`；`counter, total_seconds = divmod(seconds, period)`。
3. `min_offset, sec_offset = divmod(total_seconds, 60)`。
4. 消息是 `counter` 的 8 字节大端表示；`HMAC-SHA1(key=D, msg)`。
5. 标准参数截断得六位 `d1`：`o=digest[-1]&15`，取 `digest[o:o+4]` 的大端数，掩掉最高位，模 `1_000_000`。

这一步与原生日志的 `secondTime`、`minutesTime`、`totalsec`、`cTime`、`hmac_sha1`、`d1` 对齐。

## 2. 串号掩码与 19 位码

1. `bcd = bytes.fromhex(f"{d1:06d}")`。
2. 只用 `S` 的前四字节。四个输出字节分别为  
   `~(S[0]^bcd[0])`、`~(S[1]^bcd[1])`、`~(S[2]^bcd[2])`、`~(S[3]^bcd[0])`，每字节取低 8 位。得到 `Cardsnr1`。
3. 每字节异或 `sec_offset`（进入当前分钟内的秒数，0–59），得到 `Cardsnr1_`。注意不是异或整个窗口余数 `total_seconds`：官方 App 的 180 秒窗口实测中，`total_seconds=77 / 152` 时分别异或 `0x11 / 0x20`，即 `sec_offset=17 / 32`。
4. `k = int.from_bytes(Cardsnr1_, "big")`，按无符号十进制补足十位。
5. `cNumber19 = f"{min_offset}{sec_offset:02d}{k:010d}{d1:06d}"`。

这里不是 AES 流。早先把掩码差分成 AES-CFB 的假设已被实测中间量推翻：全零串号仍有非零掩码，串号只影响前四字节，而且改变 `sec_offset` 会改变异或值。原生的全部位运算均可直接复现。

`d1` 也参与了串号掩码，不能把这两个阶段当成互不相关的随机字段。

## 3. 19 位置换

`cNumber19Sort` 是 `cNumber19` 的固定转置，不是按数字大小排序。令 `s` 为上述 19 位字符串，零基下标顺序为：

```text
(5, 2, 4, 8, 1, 3, 9, 7, 6, 10, 16, 18, 0, 15, 11, 13, 12, 17, 14)
```

即 `sort = ''.join(s[i] for i in SORT_ORDER)`。`cQr = "0" + sort`，为 20 位十进制字符串。实现会检查生成的 `cNumber19` 必须恰好 19 位；原生这里假定字段宽度，所以这不是对任意大 `diff` 的通用接口。

## 4. 三密钥 DES 与截断 MAC

先把二十位 `cQr` 当十进制文本的 ASCII 十六进制解码，得到十字节 `M`。补 `0x80` 和足够多的 `0x00` 到 16 字节。

- `K1 = E[8:16]`；第二把独立密钥 `K2 = bytes(b ^ 0xff for b in K1)`。
- `IV = E[0:8]`。
- 前八字节用 DES-CBC、`K1`、`IV` 加密；后八字节用 `K2` 解密。最后把该八字节结果用 `K1` 再加密。

等价地，对于当前消息长度：`mac8 = E_K1(D_K2(DES_CBC_K1(M, IV) 的最后一块))`。这是零售 MAC 风格的截断构造。实现按完整填充块计算 CBC 的最后一块，并不把 `mac8` 当成可直接用于任意长度的通用标准 MAC 宣称。

`cMacTmp` 是 `mac8[:4]` 的大写十六进制。再取 `cMac = bytes([mac8[0]^mac8[2], mac8[1]^mac8[3]])`，把它按大端转整数补零到五位，得 `iMac`。最终：

```text
cToken = "17" + cNumber19Sort + f"{iMac:05d}"
```

这给出 2+19+5=26 位数字码。基准向量完整 `mac8` 为 `3165a3c4e899dc3b`，原生日志只打印了前四字节，其余由重建算法与最终五位结果验证。

## 5. 验证与证据边界

固定回归向量来自真机一次 Frida attach 内顺序调用的 13 组原生 `generateTOTP`。对每组提取的 24 个日志字段（包括时间、HMAC、串号、整数、排序码、DES 材料、MAC 与最终 token）全部与纯 Python 输出匹配，共 312 项。随后又从官方 App 的 `doGenerateTOTP` 桥接入口捕获了同一真实账户的两次动态码（相隔 75 秒，180 秒窗口内 `total_seconds=77` 与 `152`）。以 Frida 读到的原生入参（`dKey`、`eKey`、四字节 `snr`、毫秒时间戳、`diff=3`）调用本模块，两次均逐项吻合原生日志的 `d1`、`Cardsnr1_`、`k`、`cNumber19Sort`、`cMacTmp`、`cMac`、`iMac`，并精确复现桥接返回值 `cToken` 与 `cQr`。真实材料涉及账户密钥，不写入测试或文档；公开回归只保留合成向量，并新增一个 `total_seconds=151, sec_offset=31` 的非敏感长窗口分支。测试覆盖：

- 基准合成向量，以及 `snr` 各关键字节、尾部字节、全零、全一；
- `e_key` 改变只影响 DES/MAC，`d_key` 改变同时影响 HMAC 和串号掩码；
- 不同时间窗与同窗内不同 `total_seconds`；
- 单精度周期计算、非法材料拒绝与 CLI/JSON。

运行：

```powershell
python -X utf8 -m unittest -v tools.reverse.test_wanxiao_qr_native
```

### Android 端 Kotlin 实现

同一原语已移植到自研 Android App，供本机离线计算使用，不依赖 Python、Frida 或网络：

- 实现：[WanxiaoQrTotp.kt](../app/src/main/java/com/ptu/campus/wanxiao/qr/WanxiaoQrTotp.kt)。入口为 `WanxiaoQrTotp.generate(dKey, eKey, snr, timestampMs, diff)`；返回 `cToken`、`cQr` 及全部中间值。`Result.toString()` 不输出密钥或派生材料。
- 回归：[WanxiaoQrTotpTest.kt](../app/src/test/java/com/ptu/campus/wanxiao/qr/WanxiaoQrTotpTest.kt)。覆盖 13 组合成原生 oracle、基准所有中间量、同窗内不同秒偏移、仅使用 `snr` 前四字节、180 秒长窗口的 `totalSeconds >= 60` 分支、binary32 周期、非法输入，以及不泄漏密钥的字符串表示。
- 除上述可提交的合成向量外，另把 Kotlin 实现在一个临时测试中与真机官方 App 的一次真实输出做过比对，`cToken`、`cQr`、`totalSeconds`、`secOffset` 一致；临时测试及其编译产物随后已删除，真实密钥不进入源码或公开回归。

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.ptu.campus.wanxiao.qr.WanxiaoQrTotpTest" --console=plain
```

库本身不读缓存、不预设时钟源。它现已接入自研 App 的完美校园页，见下节。这里验证的是码值计算；官方服务端是否接受以及闸机/收银台的实际受理仍需单独实测。

### 自研 App 的本机动态码（已接通）

- `MainActivity` 的 `route=wanxiao` 可直达完美校园页；`PerfectCampusScreen` 把 `WanxiaoLocalCodeCard` 放在水电/一卡通入口之前。
- `WanxiaoMaterialReceiver` 受签名级权限 `com.ptu.campus.permission.WANXIAO_MATERIAL` 保护。它校验字段形状和有效期，把材料交给 `WanxiaoLocalCodeStore`；**只保存在进程内存，不写偏好、数据库、文件或日志**。没有材料时不显示占位假码。
- 材料到达后，卡片立即用 Kotlin 原生引擎计算 `cQr`，使用已有二维码组件实时呈现，并每秒跟随窗口内 `sec_offset` 刷新，同时显示 26 位码值、剩余秒数和班次偏移。“全屏展示”进入纯白大码页；点任意处退出。“清除本机材料”覆盖内存中的字节并回到待注入状态；进程重启同样不保留材料。
- 页面文案明确标为“本机生成 · 非官方界面截屏”；充值、缴费、扫一扫等仍跳官方 App，自研 App 不保存官方登录凭据。

构建与自动化回归：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.ptu.campus.wanxiao.qr.*" --console=plain
.\gradlew.bat :app:assembleDebug --console=plain
python -X utf8 tools\reverse\test_wanxiao_qr_native.py -v
```

新增 Store 测试覆盖初始空态、材料校验、批内偏移、跨窗口重算、清空/过期和过期提示；Python 测试另覆盖投递命令字段、广播确认及失败处理。构建产物为 `app/build/outputs/apk/debug/app-debug.apk`（debug 签名，不是正式渠道发布包）。

**已完成的联调：**

1. 在 Android 15 模拟器上，用明确标注的合成密钥广播到新版自研 App。进程从“待注入”变为约一秒内出码；跨窗口后自动换值，旋转/倒计时更新正常；全屏页和清除回到待注入均已实际点测。从界面读回的 26 位码用 Python 对多个时间候选复算，找到 1000 毫秒匹配区间，窗口与秒偏移也相同，证明 Kotlin UI 输出与 Python 原语逐位一致（未使用任何真实账户密钥截图）。
2. 在一台已登录官方 App、具 root 与可解锁真机上，用桥实际读取缓存并经签名权限广播；`su 0 am broadcast` 返回 `Broadcast completed`，自研 App 进程启动。真机屏幕锁定时不绕过锁屏、不读取私人通知；自动化 UI 联调使用上面的合成材料环境。不同厂商可能拦截普通 `adb install`（ColorOS 可返回 `Failure [-99]`，日志为 `OPLUS_ADB_INSTALL_CANCEL`），本机用 `su -c "pm install -r -t --user 0 <已推送APK>"` 安装成功；无需为取参关闭系统安全设置。

### 已登录真机的只读取料桥

在**已登录官方 App、屏幕可解锁、已授权调试的 Android 真机**上，可选桥接脚本可以在需要时重新取当前缓存材料并输出本机计算的动态码：

```powershell
# 仅在终端显示本机动态码
python -X utf8 tools/reverse/wanxiao_qr_live.py --seconds 10
# 同时把同一批已验证材料注入自研 App（需已安装新版且手机有 root）
python -X utf8 tools/reverse/wanxiao_qr_live.py --device f5f8399a --seconds 10 --deliver android
```

脚本重启官方 App、等界面解锁后，默认以 `--capture-mode direct` 直接调用官方运行时已公开的 `HceCoreUtil.getNewCapecKeyCache(context, customerCode, asn)` 与 `NetHceDataUtils.getCardSnr(user, context)`，读取其已经为当前登录账号返回的缓存材料和串号，不需要打开虚拟卡页，也不依赖被动等待 UI 刷新。账号标识仅在官方进程内存内使用，不输出。旧的被动观察路径保留为 `--capture-mode ui`：以 Frida 只读观察 `NetHceDataUtils.getNewCapecKeyCache` 和 `getCardSnr` 的返回值，再打开官方虚拟卡页触发它自行刷新。

两条路径都只提取计算所需的 `d/e`、四字节串号、`t3`、`timeDiff` 和到期标志；材料留在进程内存中，不写入磁盘，也不打印，终端只输出 `c_token` 与 `c_qr`。工具退出时只终止自己启动的 Frida CLI，不删除官方 App 数据，也不修改官方 App。`--seconds 0`（默认）输出一次；正数则在指定时间内按 `--interval`（默认 1 秒）刷新。设备序列号、adb、frida 路径分别可用 `--device`、`--adb`、`--frida` 覆盖；默认值可由环境变量 `ANDROID_SERIAL` 指定。附加 `--capture-timeout` 可调整等待缓存就绪的秒数。

2026-12-18 真机验证：已登录账号、弱屏锁，一次调用成功取到真实缓存材料和串号，并连续输出不同动态码，间隔 1 秒；`--deliver android` 的首批输出带 `delivered=android`。随后验证了默认 `direct` 路径：重启并重新附着官方 App 后无需打开虚拟卡页，直接读出的缓存材料指纹、串号与桥接捕获一致，并成功生成动态码、投递自研 App，得到 `delivered=android`；`ui` 观察路径继续保留。核心 `180` 秒是 TOTP secret 窗口；最终 `cToken/cQr` 的串号掩码含 `sec_offset`，因此标准循环下它**每秒**变化，不是整个 180 秒固定，也不是每 60 秒才换。广播只携带本次已合成得到的有效材料，不会每秒重复向 App 投递；自研 App 用同一批材料本地计算每秒的码。

**已验证到官方 App 的本地输出。** 固定测试密钥是人为构造的；另用真机官方桥接调用的真实材料做了逐字段核对，可以确定 Python/Kotlin 已复现该版本 App 给定材料和时间时的动态码原语。真实密钥来自运行时读取，`t3=3` 与 `timeDiff`（抓取时为 `-973` 毫秒）也是运行时缓存字段，不是写死的常量。水电 H5 协议与动态码原语已分别跑通，彼此独立。

**当前边界。** 自研 App 已能显示、刷新、全屏展示和自动重算本机码；手机上的 Frida 桥仍是从官方缓存向自研 App 送参的现成回退路径。不过取料已进一步脱离 native 模块：纯 HTTP 的 TSM 取串号/取密钥客户端在真实服务器上用一份已登录会话实测成功，并能直接接上已验证的本地算法，详见 [TSM 取料报告](wanxiao-tsm.md)。该实测复用了此前抓取的会话和设备资料，客户端尚不独立登录或自动发现资料；只打开自研 App 或只登录水电 H5 仍不会得到二维码密钥。尚未验证校园码服务器是否接受本机生成的码，是否存在设备绑定、挑战或除已观察字段外的时效限制，也没有进行真实闸机/支付受理测试。若要完全自持登录态，还需登录/会话续期及身份资料自动获取。

## 6. 复现入口

- 代码：[../tools/reverse/wanxiao_qr_native.py](../tools/reverse/wanxiao_qr_native.py)
- 测试：[../tools/reverse/test_wanxiao_qr_native.py](../tools/reverse/test_wanxiao_qr_native.py)
- 原生逆向背景与 H5 成果：[wanxiao-api.md](wanxiao-api.md)

逆向过程的库镜像、Frida 日志属于临时取证材料，不含在公开文档交付中；模块运行不依赖它们。
