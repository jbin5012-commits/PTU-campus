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
