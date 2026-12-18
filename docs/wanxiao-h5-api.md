# 完美校园「智能水电」H5 网关还原

还原日期：2026-12-18；**19:45 更新至当前线上 v2 协议并实时验证水电查询**。范围是本机工作区已提取的完美校园 APK 以及智能水电 H5；没有绕过抓包证书、Root 检测或原生壳。

## 结论

**能解包，而且真正可用的接口协议来自 APK 里的 H5 资源。**

- APK 的原生层产物有保护或损坏，不能把完整 Java 反编译当成已成功还原；本轮不再依赖它猜接口。
- `tools/reverse/out/wx_web/` 是旧 H5（v1）原始证据；`tools/reverse/out/wx_web_new/` 是 19:45 从官方 App 同款入口重定向后取得的新 Vue SPA（v2），`app.84ace3ee070c63eeda5f.js` 里的 `F(1)`、`j()`、`servletCall` 给出新版请求格式。旧 `/userwaterelecmini` 已停用，旧登录入口现在跳到 `/userwaterelec/index.html#/login`。
- Python 客户端 `tools/reverse/wanxiao_h5_client.py` 和 Android `WanxiaoSwae` / `WanxiaoEnergyClient` 已迁移 v2。持官方入口下发的新会话，真实网关只读验证成功：`geth5config`、`getbindroom`、`h5_getstuindexpage`、`getusedetail`（电/水、当月/上月）、`gettimeusedetail`、`h5_getrechargelist` 均 HTTP 200、外层 `result_: "true"`、业务 `body.result == 0`。当前读到电表余额 66.5 元、今日 8 度、本月 173.2 度；水表余额 7.1 元、今日 0.3 吨、本月 5.5 吨（查询时账号快照，不是仓库数据）。
- **v1 已退役**：晚 19:00 左右本机旧脚本还成功；19:4x 起旧 `encryptData`/`command` 请求只返回 `code_:800100646 / result_:false / message_:"客户编码不能为空"`。这不是租户代码填错。v2 去掉 `command`、改用本地时间戳和时间序列化方式、`jmData`、并校验 H5 token。下面保留 v1 历史细节供对照旧样本。
- H5 里共整理出 **45 个真实命令**：39 个走 AES 加密网关 `SWAEEncryptServlet`，另外 6 个属于登录换票、支付、报修图片上传和蓝牙的独立通道。脚本的 `call` 只发送 SWAE 命令；把另外 6 个误传给 `call` 会被明确拒绝。

> 真实 Cookie、`outid`（account）、房间校验码、姓名、房号和响应内容均未写入本文档或脚本。可复用配置在 `tools/reverse/out/`，该目录被 `.gitignore` 忽略。

## 1. 传输通道

H5 网关根地址：

```text
https://xqh5.17wanxiao.com/smartWaterAndElectricityService
```

| 路径 | 方式 | 编码 | 用途 |
|---|---|---|---|
| `/SWAEEncryptServlet` | POST | `application/x-www-form-urlencoded`，v2 `jmData`（旧 v1 为 `encryptData`）为 AES 密文 | **主网关**，39 个命令名沿用 |
| `/SWAEServlet` | POST | `multipart/form-data`，文件字段 `file` | 报修图片上传 `saverepairimg`，不加密 |
| `/goPay` | POST | 明文表单 | `$http.payApi`：`getPayInfo`、`getPayOrderDetailList` 等支付平台调用 |
| `/loginCheck` | POST | 表单 `data=<已加密的登录参数>`；响应 `resultdata` 用固定 key 解 | H5 登录换票，与 SWAE 动态 key 不同 |
| `/bleUtil` | POST | 明文表单 `method=<cmd>&param=<JSON>` | 蓝牙相关参数计算/上报，响应为明文 JSON |
| `/newcapec-ble-uuids.json` | GET | 静态 JSON | `getUUID` 蓝牙服务 UUID |

代码里还存在 `openCampusApi` 对应的 `/OpenCampusMini` plain form 辅助方法；本轮没有采集到独立的业务命令字，不把它算进 45 个命令。

## 2. SWAEEncryptServlet 协议（当前 v2）

### 2.0 v2 与旧 v1 的差异

| 项目 | 旧 v1（已停用） | 当前 v2 |
|---|---|---|
| 请求时间戳 | 13 位 Unix 毫秒 | 本地时间 `yyyyMMddHHmmss` 后直接拼 `getMilliseconds()`，**毫秒不补零**；例如 7 ms 末尾是 `7`、27 ms 末尾是 `27` |
| AES key 的 6 位前缀 | 用请求时间戳数字逐位 `n=(10n+digit)%8`；奇前6、偶后6 | 同一派生规则，只是时间戳换成 v2 串；请求必须用该串派生，响应仍用响应 13 位毫秒时间戳派生 |
| 外层明文 | `param,customercode,method,command` | `{"param":"<业务JSON字符串>","customercode":"<租户>","method":"<cmd>"}`，**不含 `command`** |
| 业务 JSON | `account,timestamp,cmd,...` | `cmd,...业务参数...,account,timestamp`（字段顺序按前端实现；解析按 JSON 字段） |
| 表单密文字段 | `encryptData` | `jmData`（表单仍有 `randomStr,timestamp,method`） |
| 鉴权 | 旧 SESSION Cookie | Cookie **并**加请求头 `Authorization: <smartWaterAndElectricityToken>`；token 由官方入口重定向时 `Set-Cookie` 下发 |
| 响应密文字段 | `encryptData` | `jmData`（旧字段客户端保留兼容仅供离线分析） |

新版直接用官方 App HAR 中记录的旧入口 `/smartWaterAndElectricityService/login?...` 带会话重放：HTTP 302 → `https://xqh5.17wanxiao.com/userwaterelec/index.html#/login`，同域 session 响应写入 `smartWaterAndElectricityToken`。随后 GET 新 SPA 静态资源；调用时带新 CookieJar 的完整 cookie 集合。没有登录动作、没有重放短信码、没有支付或改密。

### 2.1 v2 请求构造（源码对应 `app.84ace3ee070c63eeda5f.js`）

```js
// 本地 yyyyMMddHHmmss + 毫秒（不补零）
F(1) // => c = seconds + "" + r
// 10 位随机串，字符集 0-9A-Z；key = 前缀 + 随机串
j(t) // => 前缀规则同旧版；r = randomStr
servletCall(cmd, params) {
  params.account = account; params.timestamp = F(1);
  const outer = { param: JSON.stringify(params), customercode: customerCode, method: params.cmd };
  const {k, r} = j(params.timestamp);
  post("SWAEEncryptServlet", {jmData: AES(JSON.stringify(outer), k), randomStr: r, timestamp: params.timestamp, method: params.cmd},
       {headers:{Authorization: cookie("smartWaterAndElectricityToken")}});
}
// 响应：const key = j(resp.timestamp, resp.randomStr).k; JSON.parse(AES_DECRYPT(resp.jmData, key))
```

Python 对应实现：`request_timestamp()`、`build_envelope_v2(...)`、`service_call(...)`；Kotlin 对应 `WanxiaoSwae.requestTimestamp()`、`buildRequest(...)`、`WanxiaoEnergyClient.Session.call(...)`。AES 仍是 AES-128-ECB + PKCS#7，Base64 标准编码。请求/响应 key 使用各自的 timestamp 与 randomStr，不能互用。

### 2.2 响应与业务体

HTTP 200 返回 JSON `{randomStr,jmData,timestamp}`。用**响应自身**的 `timestamp`（13 位毫秒）和 `randomStr` 派生 key 解 `jmData` 得到外层：

| 外层字段 | 含义 |
|---|---|
| `result_` | 字符串 `"true"` 表示网关调用成功；不是业务成功 |
| `code_` | 网关状态码，成功实测为 `0` |
| `body` | 业务 JSON 字符串，需二次解析；`result:"0"` 才是业务成功，`message:"操作成功"` / `"参数获取成功"` 等 |
| `message_`、`sign` | 提示信息/可选签名，客户端不用它参与鉴权 |

Python `decode_response` 返回 `body_json`；Kotlin `WanxiaoSwae.decryptEnvelope` 解外层，`WanxiaoEnergyParser.unwrapBody` 拆 `body` 并检查业务 `result`。`jmData` 优先，原 `encryptData` 兼容分支仅用于离线历史样本。

### 2.3 v2 只读实测快照（2026-12-18 19:48–19:50，Asia/Shanghai）

| 命令 | 参数 | 实测结果 |
|---|---|---|
| `geth5config` | `{}` | 成功，`data` 20 个水电配置键，如支付开关、固定金额配置、冷热水提示、学校名/客服入口 |
| `getbindroom` | `{}` | 成功，`existflag:"1"`，有 `account_num/roomfullname/roomverify` 及历史 `detaillist` 两条 |
| `h5_getstuindexpage` | `{"roomverify":...}` | 成功，`modlist` 2 条：电表 `bussnesstype=0`，水表 `bussnesstype=1`，含 `odd/sumbuy/price/todayuse/monthuselist/weekuselist/linestatus/modstatus` |
| `getusedetail` | `roomverify,businesstype:"0",yearmonth:"2026-12"` | 成功，`monthuse:173.2`，`dayuselist` 17 天 |
| `getusedetail` | 同上但 `businesstype:"1"` | 成功，`monthuse:5.5`，`dayuselist` 17 天 |
| `getusedetail` | `businesstype:"0",yearmonth:"2026-11"` | 成功，`monthuse:283.6`，`dayuselist` 30 天 |
| `h5_getrechargelist` | `{"roomverify":...}` | 成功，`list` 46 个月份桶；每项 `yearmonth/monthsumbuy/monthsumbuyfare/dayrechargelist`，可解析历史充值 |
| `gettimeusedetail` | `roomverify,businesstype:"1",startdate:"2026-12-01",enddate:"2026-12-18"` | 成功，`sumuse:5.5`，`dayuselist` 17 天 |

首页 `odd` 是余额（电元/水元这里均如此显示）、`todayuse` 是日用量、`price` 是单价；`weekuselist` 有 `date/use/dayuse`，`monthuselist` 有 `yearmonth/monthuse`。当月 `getusedetail` 提供准确月累计 `monthuse`。`getbindroom.detaillist` 的 `use/odd` 是历史样例/旧字段（样例还是 2021 年），**不能当实时读数**；实时以 `h5_getstuindexpage.modlist` 为准。用量单位：电 kWh、水吨。

### 2.4 旧 v1 报文（仅历史）

设毫秒时间戳字符串为 `ts`，10 位随机串为 `rs`（字符集 `0-9A-Z`）：

1. 对 `ts` **的每一位十进制数字**计算 `n = (10*n + digit) % 8`，初值 0。
2. 派生 6 位前缀：`n` 为奇数取 `ts[:6]`，否则取 `ts[-6:]`。
3. AES 密钥是 16 个 ASCII 字节：`派生6位 + rs`。同一次请求内 `rs` 必须与表单的 `randomStr` 一致。
4. 内层业务 JSON（紧凑 JSON，无多余空格）先放 `account`、`timestamp`、`cmd`，再合入业务参数；外层明文对象字段为：

```json
{"param":"<业务JSON字符串>","customercode":"<学校/租户代码>","method":"<cmd>","command":"JBSWaterElecService"}
```

5. 对**外层整个 JSON 字符串**做 **AES-128-ECB + PKCS#7**，结果 Base64 作为 `encryptData`；发送：

```text
POST /SWAEEncryptServlet
Content-Type: application/x-www-form-urlencoded

encryptData=<Base64>&randomStr=<10位随机串>&timestamp=<13位毫秒>&method=<cmd>
```

`account` 是登录返回的 `outid`，`command` 是登录数据里的学校业务命令（实测本账号为 `JBSWaterElecService`，客户端从私有配置读取）。请求还携带同域 H5 登录 Cookie。

旧 v1 的响应：

HTTP 200 时，服务端返回含 `encryptData`、`timestamp`、`randomStr` 的 JSON。AES key 用**响应自己的** `timestamp` 按同样规则取 6 位，拼接**响应自己的** `randomStr`——不要拿请求随机串解响应。对 `encryptData` Base64 解码 → AES-128-ECB/PKCS#7 解密 → JSON，外层字段通常包括：

| 外层字段 | 含义 |
|---|---|
| `result_` | 字符串 `"true"` 表示网关调用成功；不是业务成功 |
| `code_` | 网关状态码，成功时实测为 `0` |
| `body` | 业务体；可能是 JSON 字符串，需二次 `JSON.parse` |
| `message_`、`sign` | 提示信息/可选签名，`sign` 在部分响应里出现，客户端没有用它参与鉴权 |

业务成功看 `body_json.result == 0`；失败时有 `body_json.message`。部分命令的 `body_json` 直接是列表或复合结构。

### 2.5 解析边界

- 参数必须与真实 H5 一致。尤其 `businesstype` 是 **`"1"` 水**、**`"0"` 电**；字段 `bussnesstype`（设备列表里的拼写）不要和请求参数名混用。
- 请求随机串与时间戳由客户端每次现算。同一密文重放可能失败；客户端每次重新派生 key。`service_call` 遇到传输异常或非成功结果会重建请求重试，最多两次。
- 服务端 Tomcat HTML 报错不要当 JSON 解析；脚本会把异常行压成一行。
- 个别 `body_json` 存在同名字段重复（例如 `status` 先数值后字符串）。用 Python `json.loads` 时后者覆盖前者；用强类型或流式解析器时需自行去重。

## 3. 客户端

文件：`tools/reverse/wanxiao_h5_client.py`。需要在有 `requests` 与 `cryptography` 的 Python 3 环境运行；本机系统 `python` 已验证。

```powershell
# 查看全部 45 个命令及所属通道
python tools/reverse/wanxiao_h5_client.py list

# 学校水电配置（只读）
python tools/reverse/wanxiao_h5_client.py call geth5config --param '{}'

# 当前账号已绑房间；仅把返回里的 roomverify 存到私有变量，不要发到公开日志
python tools/reverse/wanxiao_h5_client.py call getbindroom --param '{}'

# 某房间的电/水月用量。下面用占位符，实际把尖括号替换成上一步校验码
python tools/reverse/wanxiao_h5_client.py call getusedetail --param '{"roomverify":"<roomverify>","businesstype":"1","yearmonth":"2026-12"}'

# 指定日期范围用量，日期用 YYYY-MM-DD，不是斜杠格式
python tools/reverse/wanxiao_h5_client.py call gettimeusedetail --param '{"roomverify":"<roomverify>","businesstype":"0","startdate":"2026-12-01","enddate":"2026-12-18"}'

# 只输出业务体；--out 可存完整原始结果到已忽略的 out 目录
python tools/reverse/wanxiao_h5_client.py call h5_getstuindexpage --param '{"roomverify":"<roomverify>"}' --body-only --out tools/reverse/out/last_index.json
```

配置默认从 `tools/reverse/out/wx_h5_profile.json` 读取，`--profile` 可换路径。结构：

```json
{
  "cookies": "wx_h5_session_cookies.json",
  "account": "<登录返回的 outid>",
  "customercode": "<学校租户代码>",
  "command": "<可选；v1 遗留，v2 不发送>",
  "base": "https://xqh5.17wanxiao.com/smartWaterAndElectricityService"
}
```

`cookies` 可以是相对 profile 的 Cookie JSON 路径（`{name:value}` 字典或 HAR 风格的 cookie 对象数组），也可以直接内联 `{name: value}`。v2 必须有 `smartWaterAndElectricityToken`，Python 从 cookies 里取它发 `Authorization`。该 profile 与 Cookie 都是登录凭据，可能过期；不要上传版本库或公开分享。token 失效时用官方 App 入口重新下发，客户端不会自动登录或绕过 OAuth。

退出码：`0` 表示 HTTP 200、外层 `result_ == "true"` 且响应解密成功；`2` 表示失败或命令被通道保护拒绝。`--param-file` 可读取大 JSON；`--timeout` 改请求超时。离线调试可用：

```powershell
python tools/reverse/wanxiao_h5_client.py decrypt --file response.json
python tools/reverse/wanxiao_h5_client.py decrypt --file raw_jmdata.txt --timestamp 1797502753862 --random-str TESTRANDOM
```

作为库调用时：`load_profile(path)`、`service_call(cmd, param, prof)`、`aes_encrypt_b64(plain,key)`、`aes_decrypt_b64(cipher,key)`、`req_key(ts,rs)`/`resp_key(ts,rs)`、`key_suffix(ts)`。`service_call` 只接受 SWAE 命令；其余协议见下节，需要按各节格式另写专用调用，不能套 SWAE 密文。

## 4. 45 个命令清单

“额外业务字段”是客户端先在业务 JSON 中放 `account`、`timestamp`、`cmd` 后还要合入的字段。写操作、支付和蓝牙只完成静态还原，**没有执行**；不要把它们与下面已实测的只读命令混为一谈。

### 4.1 SWAEEncryptServlet（39）

#### 查询与配置

| 命令 | 额外业务字段 | 用途/返回 |
|---|---|---|
| `getLocalParam` | 文档字段 `outid`；实测 `{}` 也成功 | 登录后初始化。`body` 共 9 键：`result` 加 8 个帮助/客服/分析/运营入口 URL 字段 |
| `getbindroom` | `{}` | 已绑房间概览：`result, account_num, ver, roomfullname, isshowsubsidy, existflag, detaillist[{use,odd,businesstype,status}], message, roomverify` |
| `geth5config` | `{}` | 学校水电配置：`result, message, ver, data`；`data` 有支付开关、固定金额、冷热水提示、公众号/绑定参数等 20 个键 |
| `getzonelist` | `{}` | 绑房第一步：校区/分区 |
| `getbuildlist` | `{"zoneid":...}` | 绑房选楼 |
| `getfloorlist` | `{"buildid":...}` | 绑房选层 |
| `getroomnumlist` | `{"floorid":...}` | 绑房选房间号 |
| `getroombyaccountnum` | `{"account_num":...}` | 按房间号查房间 |
| `h5_getstuindexpage` | `{"roomverify":"..."}` | 智能水电首页：`modlist` 中有账号/房间/设备数组；设备字段包括 `mac, isble, blunum, projectcode, price, linestatus, opcount, charge_switch, accode, ecardacccode, todolist, tododata, odd, weekuselist, sumsub, totalamount, monthuselist, todayuse, modstatus, bussnesstype, devicename, expplancount, sumbuy, status` 等 |
| `h5_getrechargelist` | `{"roomverify":"..."}` | 充值/转出记录，返回按月账单及日明细列表 |
| `getorderdetail` | `{"orderid":...,"type":...,"businesstype":...,"chargetype":...}` | 订单详情 |
| `getusedetail` | `{"roomverify":"...","businesstype":"0|1","yearmonth":"YYYY-MM"}` | 按月日用量：`result, message, yearmonth, monthuse, opdtdate, dayuselist[{date,firstcolldate,daydate,status,use,dayuse,lastcolldate}]` |
| `gettimeusedetail` | `{"roomverify":"...","businesstype":"0|1","startdate":"YYYY-MM-DD","enddate":"YYYY-MM-DD"}` | 区间日用量：`result, message, startdate, enddate, sumuse, opdtdate, dayuselist[{date,use,firstcolldate,lastcolldate}]` |
| `getstroomday` | `{"businesstype":...,"roomverify":...,"starttime":...,"endtime":...,"page":...,"pagesize":...}` | 某设备消费流水 |
| `getthirdroomdayuse` | `{"businesstype":...,"roomverify":...,"starttime":...,"endtime":...,"page":...,"pagesize":...}` | 第三方设备消费流水 |
| `getpwdconfig` | `{"customerCode":...}` | 改密页的密码提示与正则配置 |
| `getschoolrefundroom` | `{}` | 毕业退费可取款设备列表 |
| `getbackfarelist` | `{"roomverify":...,"pageindex":...,"pagerows":...}` | 转出记录分页 |
| `getbackfareinfobyid` | `{"backfarepre_id":...}` | 转出记录详情 |
| `getexpplan` | `{"roomverify":...,"businesstype":...}` | 加水/加电计划 |
| `getrepairlist` | `{"pageindex":...,"pagerows":...}` | 故障报修列表 |
| `getrepairdetail` | `{"recordid":...}` | 报修详情 |
| `getrepairimg` | `{"img_dir":...}` | 报修图片 |
| `getalertsubinfo` | `{"masterType":...}` | 提醒订阅信息 |
| `getwxopenid` | `{"code":...}` | 向服务端上报微信公众号授权 code |
| `getbindmsg` | 页面上下文参数 | 绑卡/绑定流程取绑定信息 |
| `writeLogs` | `{"event":...,"value":...}` | 前端埋点上报 |

#### 登录、绑定与写入（仅静态还原，未实测）

| 命令 | 额外业务字段 | 用途/备注 |
|---|---|---|
| `bindroom` | `{"zoneid":...,"buildid":...,"floorid":...,"roomnum":...}` | 绑定房间 |
| `unbindroom` | `{"roomverifylist":[...]}` | 解绑房间 |
| `login` | 随登录上下文，含用户/学校/令牌字段 | H5 登录；页面会再用返回的 `outid`、`token`、`command` 等后续调用。字段随场景变化，不保证只传固定四键 |
| `userbind` | `{"userid":...,"username":...,"outid":...,"code":...,"password":...}` | 绑卡/绑定账号；页面计算 `password=UPPER(hex_md5(口令))`，`code=模块 44b9 的固定 key AES(口令)`（encrypt 第二参数为 1，key=`1234567887654321`） |
| `unbinduser` | `{"username":...,"outid":...,"userid":...,"password":...}` | 解绑用户；`password=UPPER(hex_md5(口令))` |
| `changepwd` | `{"customerCode":...,"oldpassword":...,"newpassword":...,"code":...,"outid":...}` | 修改密码；旧、新口令字段均为 `UPPER(hex_md5(口令))`，`code` 是固定 key `1234567887654321` 对**新明文口令**的 AES 加密（encrypt 第二参数为 1） |
| `placeorder` | `{"txamt":<分>,"subject":"<accode>","outid":...,"roomverify":...,"userid":"9999","payType":...,"host":"1","openid":...,"channel":1}` | 水电充值下单；渠道页会按微信/支付宝再补 `payType`、`wxAliUid` 等字段 |
| `h5_userrefund` | `{"orderid":...}` | 用户退款 |
| `h5schoolrefund` | `{"refundrecno":...}` | 提交毕业退费 |
| `uploadplanresult` | `{"orderid":"<JSON字符串>","result":100,"message":""}` | 上传蓝牙加水/加电结果 |
| `saverepair` | `{"roomverify":...,"report_describe":...,"imagedata":[...],"telephone":...}` | 提交报修 |
| `bindusertelephone` | `{"telephone":...}` | 完善手机号 |

### 4.2 其他通道（6，脚本不代调）

| 命令 | 实际传输 | 字段与行为 |
|---|---|---|
| `loginCheck` | `POST /loginCheck` | `loginApi({cmd:"loginCheck",param:...})`；`param` 取自登录页 URL 的加密串（去掉前导 `#/`），表单名是 `data`。成功响应有 `resultdata`，用固定 16 字符 key **`1234567812345678`** 做 AES 解密得到登录数据，随后取 `outid`、`token`、`command`。这是固定 key，与 SWAE 动态 key 无关。 |
| `getPayInfo` | `POST /goPay`，明文 `payApi` | 表单：`param=JSON.stringify(业务对象)`、`customercode`、`method=getPayInfo`、`command`。业务对象按充值页拼装 `thirdsource:"T002", token, wxToken, idserial, username(URL 编码), txcode, acccode, payamt, schoolcode, customerName(URL 编码), returnurl` 等，微信/支付宝分支不同。响应 `result_` 与 `body`（含支付 URL、jsonData、sign 等）。本轮只读还原，未实际发起充值。 |
| `getPayOrderDetailList` | `POST /goPay`，明文 `payApi` | 支付结果查询页调用 `payApi({orderno:...},"/goPay")`，对象不带 `cmd` 时前端默认 `method=getPayOrderDetailList`。表单仍是 `param` JSON 字符串、`customercode`、`method`、`command`。 |
| `saverepairimg` | `POST /SWAEServlet`，`multipart/form-data` | 直接 `uni.uploadFile`：文件字段 `file`，类型 `image`；普通字段 `account`、`customercode`、`method=saverepairimg`、`cmd=saverepairimg`、`command`。此路径**不加密**，HTTP 200 后返回业务 JSON 或 `{}`。不要发送到 `SWAEEncryptServlet`。 |
| `0001H` | `POST /bleUtil`，明文 JSON 响应 | `bleApi({cmd:"0001H",param:{mac, customer_code:<tenant>, customerid:<ecardCustomerid>}})`；服务端按 `method`/`param` 接收并返回 `result`、`R1`、`R2` 等蓝牙密钥交换材料。 |
| `GetNotiResult` | `POST /bleUtil`，明文 JSON 响应 | `bleApi({cmd:"GetNotiResult",param:{data:<收到的通知数据>,R1:<密钥>,R2:<密钥>}})`。蓝牙 `addTerminal` / 加水加电的 cmd 由服务端消息动态给出，不是稳定字面量；`getUUID` 则 GET `/newcapec-ble-uuids.json`。 |

`bleApi` 的表单封装是：`POST /bleUtil`，`method=<cmd>`、`param=JSON.stringify(业务对象)`，这里的 `param` 是**明文 JSON 字符串**，不是 SWAE 的 AES 密文。蓝牙协议还涉及加密通知与设备交互，本轮没有操作真实设备，只还原了网页侧传输与命令材料。

## 5. 实测记录（2026-12-18）

使用私有 profile 对真实网关调用，HTTP 200；下表只描述结构，不含个人数据值。

| 命令 | 业务参数摘要 | 结果 |
|---|---|---|
| `geth5config` | `{}` | `body.result=0`；`data` 含 20 个学校配置键，`ver` 有值 |
| `getbindroom` | `{}` | `body.result=0`；`existflag="1"`，`detaillist` 2 条含 `use/odd/businesstype/status` 的条目，有 `roomverify` |
| `getLocalParam` | `{}` | `body.result=0`；`result` 之外有 8 个入口/帮助/客服 URL 字段 |
| `h5_getstuindexpage` | `roomverify` | `body.result=0`；`modlist` 2 块，设备含 `mac/bussnesstype/isble/price/weekuselist/todayuse/status` 等完整字段 |
| `getusedetail` | `roomverify, businesstype:"1", yearmonth:"2026-12"` | `body.result=0`；`dayuselist` 17 条，返回 `monthuse`、逐日 `use/dayuse/status/date` |
| `gettimeusedetail` | `roomverify, businesstype:"1", startdate:"2026-12-01", enddate:"2026-12-18"` | `body.result=0`；`sumuse` 有值，`dayuselist` 17 条，逐日 `use/date` |

核对过程中还验证了：错误派生 6 位 key 会导致得到 HTTP 200 但解密 padding 失败或业务失败；按 `(10*n+digit)%8` 修正后上述接口全部通过。这比仅根据混淆 JS 猜字段多了一层真实协议确认。

## 6. 可复现工件与限制

| 工件 | 说明 |
|---|---|
| `tools/reverse/out/wx_web/index.b36ccd67.js` | 主 H5 入口，含 `serviceApi/loginApi/payApi/bleApi`、AES 实现与页面配置；原始证据 |
| `tools/reverse/out/wx_web/*.js` | 其余 H5 页面 chunk，用于各命令字段与调用分支 |
| `tools/reverse/wanxiao_h5_client.py` | SWAE 客户端、离线解密器、45 命令清单与通道保护 |
| `tools/reverse/out/wx_h5_profile.json`、`wx_h5_cookies.json` | 私有运行凭据，本地忽略，不随文档交付 |
| `docs/wanxiao-api.md` | 更早的 Android/抓包侧记录与实测接口；与本 H5 网关文档互不替代 |

尚未完成或不能保证：

1. **不是完整原生 APK 反编译成功**。原生层不能据本轮损坏的产物恢复全部 Java 接口；已拿到的完整、可运行网关来自 APK 内置 H5，这是服务端真实使用的同一套接口。
2. 6 个查询命令只读实测成功，不代表所有写接口参数已在线核对。充值、退款、改密、绑房、报修、BLE 等字段来自源码，调用方自行保证参数与业务状态。
3. Cookie 与登录 `outid` 会过期；脚本不会自动登录、刷新 Cookie、支付或完成 OAuth。`/loginCheck` 的固定 key 和 `payApi` 明文协议已整理，但未封装成自动调用。
4. 本机系统的 AES 实现默认宽松处理 Base64 解码；若换到严格校验库，先去掉传输中的 URL 编码/空白再解。前端发给真实网关的 `encryptData` 是标准 Base64，客户端请求不额外 URL 编码。
