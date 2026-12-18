# 完美校园「智能水电」接口（实测）

> 另一份「H5 源码还原 + 45 命令 + 可直接运行的 SWAE 客户端」见 [wanxiao-h5-api.md](wanxiao-h5-api.md)；本文保留 Android 抓包/OAuth 与会话链路。

> 2026-12-17 用真实账号（莆田学院，学号 202600000000）在 Android 模拟器 + 抓包实测。样本保存在 `tools/reverse/out/wx_swae_*.json`。

## 1. 入口与会话

完美校园 App 内嵌 H5：`https://xqh5.17wanxiao.com/userwaterelecmini/index.html`，接口域名 `xqh5.17wanxiao.com`，Servlet `smartWaterAndElectricityService/SWAEEncryptServlet`。

H5 不直接认 App 的 token，要先走一次 OAuth 式授权把 token 换成 H5 会话 cookie：

```
GET https://open.17wanxiao.com/api/authorize
  ?client_id=82505185e09042bc9cdb98eb2ede9b02
  &response_type=code
  &redirect_uri=https%3A%2F%2Fxqh5.17wanxiao.com%2FsmartWaterAndElectricityService%2FOpenCampus%3Fnbapply%3D1
  &versioncode=10543102
  &versionnum=1050836101
  &customerId=1355
  &systemType=Android
  &UAinfo=wanxiao
  &token=<完美校园登录后的 session uuid>
```

跟随 302：`open.17wanxiao.com/api/authorize` → `xqh5.17wanxiao.com/smartWaterAndElectricityService/OpenCampus?code=…` → `/login?customerid=1355&name=…` → `/userwaterelecmini/index.html#/?params=…`。服务端在 `xqh5.17wanxiao.com` 下发 `SESSION` cookie（还有 `SERVERID`、`acw_tc`）；`open.17wanxiao.com` 上也有同名 `SESSION`，两者必须分开存。

- token 失效时 authorize 不 302，而是停在 `open.17wanxiao.com` 的授权页（1.4KB HTML）→ 判「会话已失效，请重新登录」。
- 会话 cookie 只放内存（`WanxiaoEnergyClient.MemoryCookies`），不落盘。

## 2. SWAEEncryptServlet 报文

`POST https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEEncryptServlet`
`Content-Type: application/x-www-form-urlencoded`
头：`Origin: https://xqh5.17wanxiao.com`、`Referer: …/userwaterelecmini/index.html`、`X-Requested-With: com.newcapec.mobile.ncp`、完美校园 WebView UA。

表单字段（顺序固定）：

| 字段 | 值 |
|---|---|
| encryptData | Base64( AES-128-ECB/PKCS7( 明文 JSON, key ) ) |
| randomStr | 10 位 `A-Z0-9` 随机串 |
| timestamp | 毫秒时间戳字符串 |
| method | 命令名，如 `h5_getstuindexpage` |

key 派生：对 timestamp 逐位 `n = (10*n + digit) % 8`；`n` 为奇数取 timestamp 前 6 位，偶数取后 6 位；`key = prefix + randomStr`（16 字节）。

明文 JSON（紧凑、顺序固定）：

```json
{"param":"{\"cmd\":\"h5_getstuindexpage\",\"account\":\"202600000000\",\"timestamp\":\"1796999999999\",\"roomverify\":\"000-00--000-101\"}","customercode":"1355","method":"h5_getstuindexpage","command":"JBSWaterElecService"}
```

`param` 是**字符串**，里面 `cmd / account / timestamp` 在前，其余参数按序追加。

响应 `{"randomStr":"…","encryptData":"…","timestamp":"…"}`：用**响应里的** timestamp 与 randomStr 按同法派生 key，AES-ECB 解密得：

```json
{"code_":0,"sign":"…","result_":"true","body":"<JSON 字符串>","message_":"获取成功！"}
```

`result_` 为 `"true"` 或 `true`。`body` 再 `JSON.parse`，其中 `result` 为 `"0"` 表示业务成功，非 0 时 `message` 是错误原因（如 `参数异常：getrechargelist:businesstype参数缺失`）。

### 已知坑

- `getusedetail` 的 `dayuselist` 元素带**两个 `status` 键**（先数字 `1` 后字符串 `"1"`），`org.json` 抛 `Duplicate key "status"`。解析前用 `WanxiaoEnergyParser.dedupeStatus()` 去重（保留第一个）。
- 不带 `h5_` 前缀的 `getrechargelist` 还要 `businesstype` 参数，用 `h5_getrechargelist` 即可。
- `account` 必须是水电账号（学号/工号），传空或错误账号 `getbindroom` 返回 `existflag:"0"`，不报错。

## 3. 命令与字段

所有命令都带 `cmd / account / timestamp`，`account` 实测用学号 `202600000000`。

### 3.1 getbindroom（无额外参数）

```json
{"result":"0","account_num":"00000000000","ver":2,"roomfullname":"示例校区_示例宿舍楼_1层_101房间","isshowsubsidy":"0","existflag":"1",
 "detaillist":[{"use":"36.3","odd":"7.5","businesstype":"1","status":"1"},{"use":"1085.6","odd":"77.5","businesstype":"0","status":"1"}],
 "message":"操作成功","roomverify":"000-00--000-101"}
```

- `existflag:"1"` 已绑定房间；`roomverify` 是后续命令的房间凭据。
- `detaillist[].businesstype`：0 电、1 水；`use` = 累计用量（电 kWh / 水 t）；`odd` = 剩余量。

### 3.2 h5_getstuindexpage（extra：`roomverify`）

`body.modlist[]` 每块表（实测 2 块：`mac 1820357 accode 51101` 电表 `DDS1354|DDS1351|DDSU1351电表`；`mac 210500316 accode 51201` 水表 `CJ/T188-2004水表`）：

| 字段 | 含义 |
|---|---|
| `accode` | 511xx 电、512xx 水（`bussnesstype` 0 电 1 水） |
| `odd` | 剩余量（kWh / t） |
| `todayuse` | 今日用量 |
| `sumbuy` / `sumsub` | 自购剩余 / 补贴剩余 |
| `price` | 单价（元/kWh 或 元/t） |
| `mac` / `blunum` / `devicename` | 表号 / 蓝牙号 / 表型号 |
| `linestatus[].desc` / `modstatus[].desc` | 线路状态（「第一路:第一路一般送电」「188水表：阀值正常」）/ 阀门状态（「供水」） |
| `weekuselist[]` | 近 6 天：`{date:"12-11", weekday:"星期五", use:10, dayuse:10}` |
| `monthuselist[]` | 历史月用量：`{yearmonth:"2021.11", monthuse:4}` |
| `isshowpay` / `charge_switch` / `moneyceiling` | 缴费入口开关与限额 |

实测读数：电 `odd 77.5, todayuse 8, price 0.533, sumbuy 77.5, sumsub 0`；水 `odd 7.5, todayuse 0.4, price 2.9, sumbuy 4.3, sumsub 3.2`。`roomfullname` 为 `示例宿舍楼-101房间`。

### 3.3 h5_getrechargelist（extra：`roomverify`）

`body.list[]` 按月分组，共 46 组（2023-01 → 2026-12）：

```json
{"yearmonth":"2026-12","monthsumbuyfare":115.4,"monthsumbuy":…,
 "dayrechargelist":[{"daytime":"2026-12-07 21:01","name":"补电(联)","businesstype":0,"sumbuy":15,"sumbuyfare":8,"orderid":1322478,"chargetype":2,"acccode":201,"refund_status":-1,"refund_note":"非充值账单，无法退费","type":1,"bill_type":2,"iscorrect":0},
                   {"daytime":"2026-12-07 21:01","name":"补冷水(联)","businesstype":1,"sumbuy":6,"sumbuyfare":17.4,…},
                   {"daytime":"2026-12-07 09:37","name":"一卡通购电","businesstype":0,"sumbuy":168.85,"sumbuyfare":90,"chargetype":1,…}]}
```

- `monthsumbuyfare` 当月合计金额（元）；`sumbuyfare` 单笔金额；`sumbuy` 数量（电 kWh / 水 t）。
- `chargetype`：1 一卡通圈存、2 补电/补冷水（联网下发）、3 退款相关（`refund_status` 3 已退）。
- 其余名称：`一卡通购水`、`一卡通购冷/热水` 等。

### 3.4 getusedetail（extra：`roomverify`、`businesstype` 0/1、`yearmonth` "2026-12"）

```json
{"result":"0","yearmonth":"2026-12","monthuse":"162.2","opdtdate":"2026-12-16",
 "dayuselist":[{"date":"2026-12-16","daydate":"2026-12-16","use":10,"dayuse":10,"status":1,"status":"1","firstcolldate":"2026-12-15 21:59:48","lastcolldate":"2026-12-16 23:51:22"}]}
```

实测：2026-12 电 `monthuse 162.2`（16 天），水 `monthuse 5.0`；2026-11 电 283.6（30 天），水 10.9。

### 3.5 gettimeusedetail（extra：`roomverify`、`businesstype`、`startdate`、`enddate`）

```json
{"result":"0","startdate":"2026-12-11","enddate":"2026-12-17","sumuse":"51.0","opdtdate":"2026-12-11",
 "dayuselist":[{"date":"2026-12-11","use":10.0,"firstcolldate":"2026-12-10 22:54:06","lastcolldate":"2026-12-11 23:03:02"}]}
```

`sumuse` 区间合计；实测 12-11 → 12-17 电 51.0 kWh（6 天：10+8+9.1+6.9+7+10）。

## 4. 客户端实现对应

| 文件 | 职责 |
|---|---|
| `app/src/main/java/com/ptu/campus/net/WanxiaoSwae.kt` | key 派生、AES-128-ECB 加解密、固定顺序 JSON 构造、解信封 |
| `app/src/main/java/com/ptu/campus/net/WanxiaoEnergyClient.kt` | authorize 换 cookie（内存 CookieJar）、SWAE POST、`sync()` 一次拉齐 |
| `app/src/main/java/com/ptu/campus/net/WanxiaoEnergyParser.kt` | body 解析为 `WxMeter / WxRechargeMonth / WxUseMonth / BindRoom`、`dedupeStatus` |
| `app/src/main/java/com/ptu/campus/data/Models.kt` | `WanxiaoEnergy` 等模型 + Codec（schema 5） |
| `app/src/main/java/com/ptu/campus/ui/AppViewModel.kt` | `wanxiaoSyncEnergy(outId)`、`wanxiaoLoadUseMonth(kind, month)` |
| `app/src/main/java/com/ptu/campus/ui/screens/PerfectCampusScreen.kt` | 水电卡片 / 充值记录 / 逐日用量 UI |
| `app/src/test/java/com/ptu/campus/WanxiaoEnergyTest.kt` | 10 条回归测试（真实样本） |

## 5. 其他相关入口（同一次抓包确认，未接入）

- 云缴费：`https://h5cloud.17wanxiao.com:18443/CloudPayment/user/pay.do?...&token=<session>` → `/CloudPayment/bill/querySelfPayList.do` 返回学校缴费项目（莆田学院 7 项：旧校区购电、新校区东/中/西部购水/购电）。
- 校园码：`qrcode.17wanxiao.com/vitualcardh5` 只有静态菜单 JSON；虚拟卡由 App 本地 HCE 生成，无服务端取码接口。

## 6. 校园码 / 付款码逆向结论（2026-12-17 补）

付款码要的是完美校园「校园码」（虚拟卡 `17code`，`paymentWords="校园码"`，`campusCodeSeat.url="wanxiao://17wanxiao.com?page=virtualEcard"`，`dcPayCodeFirst="vcard"`）。结论：**没有可用的服务端取码接口**，本机也无法离线生成。

- `https://ecardpay.17wanxiao.com/tsm_iface/app_service.action`（POST JSON：`appVersion=1050836101, command, customerCode=1355, imei, mobileModel, os, partner=1, sessionId=<session>, msisdn`）实测：
  - `getCustomerPayType` → `{"alipay":false,"unionpay":false,"wechatpay":false}`
  - `getUserPayType` → `{"payTypes":[],"resultCode":0}`
  - `getPayCode` 带 `payid`（小写）→ 2101 `error payId!`（试了 1..40、100、101、1355、77222、202600000000、80730135、10001 均 error）
  - 其它命令 → `resultCode 96 nosuport this operator:…`
- jadx 反编译 `wx_dex3/dex1_75bd96d3a000.dex` → `tools/reverse/out/jadx_vc`（3482 个 java）：
  - `com.newcapec.mobile.virtualcard.presenter.VirtualCardHomePresenter.getQrCode`：`payid≠0` 走 `UnionGetPayCodeReq(customerCode, sessionId, payid, deviceID)` 发 tsm；否则 `getCode()` 走 **HCE 本地 TOTP**：`NetHceDataUtils.getCardSnr` → `getNewCapecKey` → `CapecHceCoreUtil.doGenerateTOTP(D, E, SCARDSNR, T3, timeDiff…)`。
  - `com.newcapec.mobile.campuscode.business.CampusCodeGenUtils.genCode` 拼 17code，需要服务端 `GetCampusCodeKeyResult` 下发的 `wanxiao/newcapec KeyBean`（d/e/t3）、`cardsnr`、`newUid`。
  - `CampusCodeServiceApi.requestPost` 的 URL 常量在 `m.b`，经 `com.stub.StubApp.getString2` 加固解密（native interface14），未取到明文；单类反编译存 `tools/reverse/out/mb_class.java`。
- 登录 `user` 里与校园码相关的字段：`paymentWords="校园码"`, `ncpQrCodeArray=["17code"]`, `dcPayCodeFirst="vcard"`, `dcPayCodeSwitch="0"`, `ecardCustomerid=77222`, `newUid=CA21B3B0`, `userPaymentCode=1`, `payPassword=false`, `bindEcardInfo.cardNo=1515911`, `dpcode=00000000`。
- 官方 App `com.newcapec.mobile.ncp` 装在模拟器 x86_64 上加固初始化 SIGSEGV 闪退，无法在模拟器内取码。

因此 App 里付款码页（`IdentityScreen` 第 2 个分段）改为：说明 + 「打开完美校园校园码」（深链 `wanxiao://17wanxiao.com?page=virtualEcard`，失败回退 `getLaunchIntentForPackage("com.newcapec.mobile.ncp")`）+「录入校园码」（把官方 App 里显示的码值原样存 `IdentityInfo.paymentCode`，本机生成二维码）+ 底部 NFC 读卡（可从另一台显示校园码的手机读）。

## 7. 完美校园登录（仅短信）

- `WanxiaoClient.loginWithSms(phone, smsCode, deviceId)`：`registerUsersByTelAndLoginNew.action`，`sms,mobile,type="2"`；`sendSmsCode` 走 `gainMatrixCaptcha.action`（`requestMethod=SMS_SEND, type=sms`）。
- **token 取 `exchangeSecretkey` 返回的 session uuid**（`LoginResult.token = session`），不是登录响应里的其它字段；之前取错字段导致 SWAE `authorize` 停在授权页、`getbindroom` 返回 `existflag=0` 误报「未绑定宿舍」。修复后实测电余 76.5 kWh / 水余 7.5 t 正常拉取。
- `deviceId` 首次随机 UUID 存 `ptu_wanxiao_device` prefs，无需手填。

## 8. 改向：完美校园一律纯跳转（2026-12-18）

站内登录 / 同步 / 下单全部下线，改为与「平台取件码」同一模式的一键直达，彻底避开同账号互踢。

- 新文件 pp/src/main/java/com/ptu/campus/wanxiao/WanxiaoJump.kt：WanxiaoDestination（RECHARGE / CAMPUS_CODE / SCAN / LIFE_PAY / BIND_CARD / HOME）+ WanxiaoLauncher.open()，降级顺序为深链（限定 com.newcapec.mobile.ncp）→ 拉起官方 App → 应用商店页。
- 已实测（emulator-5554，PTU uid 10216 → 官方 SchemeTransferActivity）：
  - wanxiao://17wanxiao.com?page=chargeMoney（去充值）
  - wanxiao://17wanxiao.com?page=virtualEcard（校园码）
  - wanxiao://17wanxiao.com?page=bindEcard（绑卡，取自官方 cap-epay-sdk-min.js）
  - 扫一扫 / 水电缴费 / 首页无公开 page 名，直接拉起官方 App 首页（getLaunchIntentForPackage → LAUNCHER category 兜底）。
- AndroidManifest.xml 的 <queries> 增加 wanxiao scheme，否则 Android 11+
esolveActivity 恒为 null。
- PerfectCampusScreen 重写为跳转页（保留本机热水记账 HotWaterCard）；YktScreen 重写为「去充值 / 校园码」+ 最近一次同步的只读缓存；IdentityScreen 校园码按钮改调 WanxiaoLauncher；MainActivity 的 Route.PerfectCampus 调用去掉登录回调；Route.kt 删除本轮临时加的 Scan / CashDesk 路由。
- 官方 App 是加固壳（StubApp native 解密），x86_64 模拟器上 SplashActivity.onCreate 抛 UnsatisfiedLinkError 直接崩；真机 arm64 不受影响。深链派发日志：START u0 {act=VIEW dat=wanxiao://17wanxiao.com/... pkg=com.newcapec.mobile.ncp cmp=.../SchemeTransferActivity} from uid 10216。
