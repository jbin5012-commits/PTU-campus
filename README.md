> ## 💬 QQ 交流群：**586395070**
>
> 使用问题、功能建议、Bug 反馈都欢迎进群交流.
>
> 📥 最新版下载：[GitHub Releases](https://github.com/jbin5012-commits/PTU-campus/releases/latest)

<div align="center">

# PTU Campus · 校园一站式客户端

**莆田学院校园生活一站式 Android 应用** · 原生 Kotlin + Jetpack Compose

课表 · 统一待办 · 作业 · 考试 · 空教室 · 快递取件 · 水电一卡通 · 今日校园 · 校园网自动认证 · 桌面小组件

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)](#-快速开始)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-7F52FF?logo=kotlin&logoColor=white)](#-技术栈)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202024.09.03-4285F4?logo=jetpackcompose&logoColor=white)](#-技术栈)
[![minSdk](https://img.shields.io/badge/minSdk-26%20%C2%B7%20targetSdk%2035-blue)](#-技术栈)
[![Tests](https://img.shields.io/badge/unit%20tests-249%20passed-brightgreen)](#-测试)
[![License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

[功能特性](#-功能特性) · [界面预览](#-界面预览) · [架构](#-项目结构) · [快速开始](#-快速开始) · [接口文档](#-接口逆向文档) · [测试](#-测试)

</div>

> **v1.6.1 已发布**：`versionName 1.6.1`，正式签名包见 GitHub Releases。本版在「生活」新增 **胖乖生活只读查询**：手机号 + 短信验证码登录（阿里云滑块由用户手动完成），粘贴二维码 / 相册识码或手动选字段，查看饮水、洗烘等设备的资料、可选附加项与可预约服务；界面沿用 PtuTheme，不解锁、不预约、不下单、不支付。更新内容见 [CHANGELOG](CHANGELOG.md)。
>
> 上一正式版 v1.6.0 为 Gemini UI 界面焕新；更早的 v1.5.2 新增图书馆馆藏检索与空间预约，协议与边界见 [图书馆接口说明](docs/libtop-api.md)。

> **v2.0.0 测试版**：`versionName 2.0.0` / `versionCode 8`，已构建**内部测试包**，未发布。本版新增实验课逐周导入与冲突分栏、作业+考试统一待办、提醒直达条目、10 款界面字体；与演示视频的逐项对照及未接入项见 [v2.0 对标说明](docs/v2.0-benchmark.md)。

---

## 这是什么

**PTU Campus** 是为莆田学院同学做的校园生活一站式 Android 应用。以前查课表要开教务、看作业要开学习通、取快递要翻好几个平台、连校园网还要手动认证——现在把这些都装进一个 App：打开就能看清今天的课、待交作业、考试倒计时、空教室、快递取件码和宿舍水电，连上校园网 Wi-Fi 后自动完成认证，今日校园查寝也能按配置自动处理。

- **学习不漏事**：正方教务 + 学习通同步课表、作业、考试，空教室实时查询，作业和考试提前 1 小时提醒。
- **实验课也进同一张课表**：实验平台导出 JSON / CSV 导入，按精确周次排入；与理论课撞节次时并排显示，实验项目、实验室、分组在详情里可查。
- **一个待办页收齐**：作业与考试按截止时间合并，已逾期 / 3 天内 / 之后分组，按学习通、智慧树、教务、手动筛选，点通知直接跳到对应条目。
- **生活少切换**：快递物流与取件码聚合、图书馆馆藏检索与空间预约、胖乖生活饮水洗烘设备只读查询、完美校园水电与一卡通入口、校园身份码、NFC 读卡，常用功能一处直达。
- **校园网自动认证**：检测到校园网未认证时自动完成 Portal 登录，不用每次手动输账号密码。
- **今日校园 · 自动查寝**：任务查询与签到、可配置时间窗、定位与照片池、运行历史，登录凭据由 Android Keystore 加密保存。
- **四套主题 + 10 款字体 + 深色模式**：晴空蓝、学院红、奶油手账、朱砂丹青；默认、宋体、楷体、手写体等 10 款字体（含 6 款内置 OFL 中文字体）；通知、公告弹窗和底部导航都会跟随主题与深浅色变化。
- **后台同步 + 桌面小组件**：周期同步与实时同步服务持续更新数据，6 款小组件把课表、提醒和取件码放到桌面上。
- **应用内更新**：新版本发布到 GitHub Releases 后，可在 App 内检查、下载并覆盖安装（正式版之间）。
- **100% 原生、数据本地存**：Kotlin + Jetpack Compose，无 WebView 套壳（认证页除外）；数据保存在本地，账号密码用 Android Keystore 加密，仓库不含演示数据和个人数据。

> 本项目为个人学习作品，非学校官方应用；各平台接口可能随版本更新而变化。使用中遇到问题，欢迎加入 QQ 交流群 **586395070** 反馈。

---

## ✨ 功能特性

### 📚 学习

| 模块 | 能力 |
| --- | --- |
| **课表** | 周视图、单双周 / 精确周次、任意周切换、今日高亮、手动增删课程（同星期同节次同周次冲突检测）、JSON / CSV 导入、实验平台导入、同时段冲突并排分栏 |
| **正方教务** | 智慧莆院统一身份认证（SM2 加密账密 + 自动识别滑块拼图）→ WebVPN → 教务单点登录；拉取课表（含单双周与散周拆分）、考试、实践课；Cookie 持久化，会话过期自动重登一次 |
| **学习通** | 账号密码直连（AES-128-CBC `fanyalogin`）或网页 Cookie 导入；同步课程、未交作业（含真实截止时间）、已发布考试；截止时间本地缓存，增量刷新 |
| **统一待办** | 作业 + 考试合并时间线，已逾期 / 3 天内 / 之后 / 已完成，来源筛选（学习通 / 智慧树 / 教务 / 手动）、按课程、紧急计数；提醒直接高亮对应条目 |
| **作业聚合** | 按课程分组、剩余时间倒计时、标记已交 / 手动添加、到期前 1 小时通知直达指定作业；支持智慧树 JSON / CSV 导入并保留已交状态 |
| **考试安排** | 学期标签、可翻月日历、同日多场标记、开考倒计时与 1 小时提醒；支持手动添加 / 导入 / 教务读取，待办中与作业统一排序 |
| **空教室** | 紫霄 / 学园两校区，按周次、星期、节次、教学楼实时查询教务空闲教室；未登录时退回按已导入课表推算 |

### 🚚 快递与取件

| 模块 | 能力 |
| --- | --- |
| **物流查询** | 粘贴单号 → 快递 100 `autoComNum` 自动识别快递公司 → `query` 拉轨迹；顺丰等可补收件人手机后四位；最新轨迹到达驿站 / 菜鸟 / 丰巢 / 快递柜 / 代收点 → 自动标「待取件」，已签收 / 派件中 / 异常 / 退回分别标注 |
| **快递 100 账号同步** | 手机号 + 图形验证码 + 短信验证码登录快递 100，`myquerylist` 拉取全平台（淘宝 / 拼多多 / 京东 / 顺丰…）绑定包裹列表并合并进本地，保留已有取件码与驿站信息 |
| **包裹管理** | 平台筛选、单号搜索、按驿站聚合、待取 / 运输 / 签收统计、取件码全屏条码、标记已取件、删除 |
| **平台取件码** | 菜鸟 / 淘宝 / 拼多多取件码，淘宝 / 拼多多 / 京东 / 小红书待取列表；7 条深链按「官方 App → 网页」降级，可钉到桌面 |

### 🏠 校园生活

| 模块 | 能力 |
| --- | --- |
| **完美校园** | 全链路独立闭环，不需要安装或打开官方 App：App 内手机号短信登录得到独立会话 → TSM 同步取料 → 本机原生算法每秒刷新动态码，密钥仅在内存；同一会话只读同步智能水电（电/水余量、今日/累计、近两月日用量）与一卡通余额/流水。后台自动同步也只用独立会话，不再读旧官方 H5 令牌。详见 [TSM 与独立闭环](docs/wanxiao-tsm.md)、[原生二维码说明](docs/wanxiao-qr-native.md) |
| **胖乖生活** | 「生活 → 胖乖生活」只读查询：手机号 + 短信验证码登录，阿里云安全验证由用户手动拖动滑块完成；支持粘贴二维码链接、相册识码或手动选择字段输入设备编码，查看扫码摘要、设备详情与公告、可选附加项、可预约服务。仅提供信息查询，不解锁、不预约、不下单、不支付；短信验证码不保存，登录凭证由 Keystore 加密保存 |
| **今日校园 · 自动查寝** | 独立 `cpdaily` 模块：手机号 + 短信验证码登录并自动保存 Cookie（IAP 图形码 / 手动 Cookie 备用），任务列表与详情拉取，按配置时间段预热、轮询、提交签到（秒级时间抖动与随机延迟可调），无感定位 / 相册选图与照片池轮换；前台服务 + 开机恢复，登录凭据 Keystore 加密保存 |
| **校园网自动认证** | 检测 Wi-Fi 状态与系统联网校验结果；未认证时动态发现 Captive Portal 并提交 Dr.COM 表单（账号密码 Keystore AES-256-GCM 保存）；支持前台守护服务、网络变化监听、应用内认证页手动兜底 |
| **图书馆** | 馆藏检索（超星发现，匿名可查，含在架 / 馆藏 / 电子书数量）；空间预约经智慧莆院统一认证登录后查询静音舱 / 研讨室房间与已被预约时段，按官方预约规则（单位时长、开放时间、人数、提前天数）生成可选时段并提交预约；我的预约可取消、可看审核状态与开门密码。详见 [图书馆接口说明](docs/libtop-api.md) |
| **NFC 读卡** | ReaderMode 读取 NDEF 文本 / URI / 纯 UID（NTAG、MIFARE、校园卡、手环），写入身份码 / 付款码，保留读卡历史 |
| **校园身份码** | Code128 条码全屏展示，离线可用 |
| **付款码** | 完美校园动态校园码 QR 展示：接收经签名的内存材料后在本机计算、自动刷新，支持全屏与一键清除；未取得真实材料时不伪造码值 |

### ⚙️ 同步、提醒与个性化

| 模块 | 能力 |
| --- | --- |
| **实时同步** | 前台常驻服务 `RealtimeSyncService`（`dataSync` 类型），默认 60 秒一轮（可调 15–600 秒），串行轮询学习通 / 正方教务 / 在途快递，数据变化即刷新本地与界面 |
| **周期同步** | JobScheduler 周期任务（1 / 2 / 4 / 6 / 12 小时，默认 2 小时，需联网且电量不低，重启后保持）；打开 App 距上次超过 15 分钟静默补一次 |
| **桌面小组件** | 6 款：常用功能 4×2、今日课表列表 4×4、一周网格课表 4×4、明日预告 4×2、极简下节提醒 2×2、取件码快捷条 4×1；支持预览全部渲染效果 |
| **提醒** | 作业 / 考试开考前 1 小时本地通知，点击直达对应页面 |
| **四套设计** | 晴空蓝（蓝白玻璃拟态）· 学院红（红白撞色）· 奶油手账（暖调奶油纸感）· 朱砂丹青（宣纸朱砂 · 水墨仙鹤）；10 款界面字体（含 6 款内置 OFL 中文字体，许可全文可在应用内查看）；深色模式；自定义头像（相册裁剪）、昵称、壁纸；设置项即时生效并持久化 |
| **数据管理** | 整库 JSON 备份导出到剪贴板 / 从剪贴板恢复 / 清空全部本地数据（二次确认） |

---

## 📱 界面预览

**晴空蓝（默认）** · 蓝白玻璃拟态

| 首页 | 课表 | 学习 | 快递 |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/01-home-sky.png" width="220"> | <img src="screenshots/11-timetable-tab-sky.png" width="220"> | <img src="screenshots/03-study.png" width="220"> | <img src="screenshots/04-express.png" width="220"> |

| 生活 | 我的（外观 / 壁纸 / 同步） | 深色模式 |
| :---: | :---: | :---: |
| <img src="screenshots/06-life.png" width="220"> | <img src="screenshots/05-me.png" width="220"> | <img src="screenshots/12-timetable-tab-dark.png" width="220"> |

**学院红** · 红白撞色

| 首页 | 学习 | 快递 |
| :---: | :---: | :---: |
| <img src="screenshots/07-skin-campus-home.png" width="220"> | <img src="screenshots/08-skin-campus-study.png" width="220"> | <img src="screenshots/09-skin-campus-express.png" width="220"> |

> 以上均为 Android 模拟器（Pixel 6，1080×2400）实机截图。

---

## 🏗 项目结构

```
ptu/
├── app/src/main/java/com/ptu/campus/
│   ├── MainActivity.kt          # 单 Activity 入口、路由、底部 5 个常驻页签
│   ├── PtuApp.kt                # Application：初始化仓库 / 小组件 / 提醒 / 同步 / 认证守护
│   ├── data/                    # Models（AppData / Course / Exam / Assignment / Parcel / NetConfig / 完美校园…）
│   │                            # Repository（SharedPreferences 全量 JSON + 乐观更新）、Crypto（Keystore AES-GCM）
│   ├── net/                     # ChaoxingClient / ChaoxingParser      学习通
│   │                            # JwClient / JwParser                  正方教务（SM2、WebVPN、滑块）
│   │                            # WanxiaoClient / WanxiaoEnergyClient / WanxiaoSwae / WanxiaoEnergyParser  完美校园 + 智能水电
│   │                            # ParcelTracker / Kd100Client          快递 100 物流查询 + 账号同步
│   │                            # CampusNetService                     校园网前台守护
│   ├── sync/                    # AutoSync（全量同步编排）、AutoSyncJobService、RealtimeSyncService
│   ├── util/                    # CampusNetClient（Portal 探测 / Dr.COM 表单）、Code128、NfcParser、导入器、时间工具
│   ├── cpdaily/                 # 今日校园自动查寝：协议加密、登录、任务调度、自动服务、通知、照片池
│   ├── pangguai/                # 胖乖生活只读客户端、签名、二维码解析、Keystore 加密会话
│   ├── ui/                      # AppViewModel、Theme（晴空蓝 / 学院红 / 奶油手账 / 朱砂丹青四套主题）、Wallpaper、Components、Route、NfcReader
│   │   └── screens/             # 课表 / 学习 / 快递 / 我的 / 教务 / 学习通 / 完美校园 / 胖乖生活 / 校园网 / 空教室 / NFC / 取件码 …
│   ├── widget/                  # 6 款 AppWidgetProvider + 位图渲染
│   ├── reminder/                # AlarmManager 提醒调度
│   └── pickup/                  # 平台取件码深链、快捷方式、广播接收
├── app/src/test/                # 27 个测试类，264 条 JVM 单元测试
├── docs/                        # 接口逆向文档：chaoxing-api.md · jw-api.md · wanxiao-api.md · v1.4-optimization.md
├── tools/reverse/               # 抓包 / Frida Hook / 反编译 / 协议回归脚本（逆向工具箱）
├── screenshots/                 # README 精选截图
├── promo/                       # 宣传片生成脚本（PIL + ffmpeg + SAPI 旁白）
└── dist/                        # 构建产物（APK、源码包）
```

---

## 🧱 技术栈

| 类别 | 选型 |
| --- | --- |
| 语言 | Kotlin 1.9.24（JVM target 17） |
| UI | Jetpack Compose（BOM 2024.09.03）、Material 3、material-icons-extended |
| 架构 | 单 Activity + `AppViewModel`（AndroidViewModel）+ StateFlow / Compose State + Repository 单一数据源 |
| 网络 | OkHttp 4.12.0（手动 CookieJar、重定向控制、自定义超时） |
| 加密 | AndroidKeyStore AES-256-GCM（本地账密）、BouncyCastle 1.77（SM2 公钥加密）、AES-CBC / AES-ECB（平台协议） |
| 条码 | ZXing core 3.5.3（Code128 / QR） |
| 后台 | JobScheduler、前台 Service、AlarmManager、AppWidgetProvider、ConnectivityManager.NetworkCallback |
| 构建 | Gradle 8.13、Android Gradle Plugin 8.7.3、compileSdk / targetSdk 35、minSdk 26 |

---

## 🚀 快速开始

### 环境要求

- JDK 17 或更高（开发时使用 JDK 21）
- Android SDK Platform 35 + Build-Tools
- Android Studio Ladybug 或更新（可选，命令行即可构建）

### 构建 Debug APK

```bash
# Windows
set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk
gradlew.bat :app:assembleDebug --console=plain

# macOS / Linux
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew :app:assembleDebug --console=plain
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

也可以直接双击 `build-and-run.bat`（加 `--install` 会在构建后 `adb install -r` 并启动）。

### 运行单元测试

```bash
gradlew.bat :app:testDebugUnitTest --offline --console=plain
```

测试报告：`app/build/reports/tests/testDebugUnitTest/index.html`

### 安装到设备 / 模拟器

```bash
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.ptu.campus/.MainActivity
```

### 首次使用

1. 打开 App，底部导航为 **首页 · 课表 · 学习 · 生活 · 我的**；课表是常驻页签，首页与教务的课表入口也直接切到此处。
2. **学习 → 学习通账号**：账号密码登录，或从已登录网页导入 Cookie。
3. **生活 → 正方教务**：使用智慧莆院统一身份认证登录，自动拉取课表、考试与实践课。
4. **生活 → 完美校园**：在「独立账号」卡片用本人手机号 + 短信验证码登录，自动保存加密档案并尝试 TSM 取料；随后在「智能水电」点「同步水电」、在「一卡通」点「同步余额与流水」，都复用这一份独立会话。动态码、水电、一卡通与后台同步不再依赖官方 App；本应用不提供充值/代收。旧版加密档案（v1）没有校园卡账户号时，首次同步在「智能水电」里填一次本人校园卡账户号即可，成功后自动记住；重新短信登录也会自动带入。
5. **生活 → 校园网**：填写认证页地址（默认已预置 `http://192.168.115.8/a79.htm?...`）与账号密码，开启自动认证 / 后台守护。
6. **快递 → 物流查询**：可直接粘贴单号查询，或使用「快递 100 账号同步」短信登录拉取全平台包裹。
7. **生活 → 图书馆**：馆藏检索无需登录；空间预约首次使用时经智慧莆院统一认证登录一次，之后可查询静音舱 / 研讨室空闲时段并提交预约、在「我的预约」里取消。
8. **我的 → 后台自动同步 / 实时同步**：按需开启并选择间隔。

---

## 🔐 数据与隐私

- 所有业务数据保存在应用私有 `SharedPreferences`（`ptu_campus_store`，全量 JSON），不上传任何自建服务器。
- 教务 / 学习通 / 完美校园 / 快递 100 的密码或会话 Cookie 分别存于各自命名空间，账号密码经 Android Keystore（AES-256-GCM，别名 `ptu_campus_net_key`）加密后再落盘。
- 校园网认证仅在本机向认证页提交表单，不保存明文密码。
- 备份导出为 JSON 文本（经剪贴板或文件）。
- 请求直接发往各平台官方域名（`*.chaoxing.com`、`webvpn.ptu.edu.cn`、`172-16-9-206.webvpn.ptu.edu.cn`、`open.17wanxiao.com`、`xqh5.17wanxiao.com`、`m.kuaidi100.com`、`www.kuaidi100.com`、`mptu.ic.libtop.com`、`mfindptu.libsp.cn`、`userapi.qiekj.com`）；阿里云滑块验证资源由 `*.alicdn.com` / `*.aliyuncs.com` / `*.aliyun.com` 加载。

---

## 🧪 测试

264 条 JVM 单元测试（不需要设备，27 个测试类）：

| 测试类 | 覆盖 |
| --- | --- |
| `ChaoxingProtocolTest` | 学习通课程 / 作业 / 考试 / 截止时间解析，AES 表单加密，Cookie 处理 |
| `JwParserTest` | 正方课表、单双周 / 散周拆分、实践课、考试、空教室解析 |
| `WanxiaoProtocolTest` | 完美校园签名、RSA / 3DES 封装、验证码流程 |
| `WanxiaoEnergyTest` | SWAE 请求构造与 AES 往返、绑定房间、水电读数、充值、逐日用量、缓存编解码 |
| `ParcelTrackerTest` | 快递状态映射（待取 / 签收 / 退回 / 异常 / 派件）、驿站名提取、合并逻辑 |
| `Kd100SyncTest` | 快递 100 账号列表解析、去重、合并保留本地字段、公司名映射 |
| `NfcParserTest` | NDEF 文本 / URI / UID 解析 |
| `CoreLogicTest` | 课表周次、提醒、数据编解码等核心逻辑 |
| `AgendaRegressionTest` | 首页今日日程 / 待办聚合回归 |
| `CrashLogAndPayTest` | 崩溃日志落盘与付款码逻辑 |
| `FeatureLogicTest` | 功能逻辑回归（小组件指纹、身份码等） |
| `RemoteFeatureTest` | 远程公告 / 更新弹窗队列与版本比较 |
| `cpdaily.CpdailyModuleTest` | 今日校园：AES / DES / iap 加密向量、提交信封、签到时间窗、抖动与地点、登录态分类与退避、任务解析去重、配置与状态编解码 |
| `cpdaily.CpdailyAuthFlowTest` | 今日校园登录：图形码魔数校验、瞬时故障单次重试与终止条件、短信发送脱敏、登录错误码、会话校验、CAS Cookie 换取与续签防旧响应覆盖（本地 MockWebServer） |
| `cpdaily.HotPathPerfTest` | v1.4 热路径微基准：调用者提取 / 账号清洗正则、签到时间窗解析（含缓存命中）；校验正确性并输出 `PERF_BENCH`，严格加速门槛仅在本地设置 `PTU_PERF_ENFORCE=true` 时启用 |
| `TimetableLayoutTest` | v1.5.1 课表页：本周课程排序、单双周非本周占位、结课/未开始过滤、同时段占位冲突优先级 |
| `ThemeTokensTest` | v1.5.1 四套主题 / 深浅色下课程块与文字对比度，以及现有主题令牌约束 |
| `V2FeaturesTest` | v2.0.0：新旧数据编解码、精确周次与实验导入、冲突分栏车道、统一待办聚合、外部待办坏行与日期格式、字体目录 |
| `LibraryTest` | v1.5.2 图书馆：规则解析与身份匹配、时段生成与校验、`LibtopClient` 请求形状（MockWebServer）、401 识别、OPAC 检索与在架数量合并 |
| `PangguaiClientTest` | v1.6.1 胖乖生活：固定时间戳签名向量、`needCaptcha` / `sendCode` / `login` / `checkCaptcha` 请求与响应、MockWebServer 扫码字段、设备详情、附加项与可预约服务解析、空附加项过滤 |
| `PangguaiQrTest` | v1.6.1 胖乖生活：二维码链接 / 纯文本解析、`NQT` > `IMEI` > `SN` 优先级、`goodsId` 兼容、手机号规范化与边界 |

---

## 🔄 同步机制

```
                    ┌───────────────────────────────────────────────┐
                    │                AutoSync.runAll()              │
                    │  学习通 → 正方教务 → 完美校园 → 在途快递 → 刷新 │
                    └───────────────▲───────────────▲───────────────┘
                                    │               │
       ┌────────────────────────────┘               └─────────────────────────┐
       │                                                                      │
┌──────┴───────────────┐   ┌─────────────────────────┐   ┌──────────────────┴──────┐
│ AutoSyncJobService   │   │ RealtimeSyncService     │   │ 前台打开 / 手动「立即同步」│
│ JobScheduler 周期任务 │   │ 前台常驻，默认 60 s 一轮 │   │ 距上次 >15 min 静默补同步 │
│ 1/2/4/6/12 h，有网   │   │ 15–600 s 可调            │   │                          │
└──────────────────────┘   └─────────────────────────┘   └──────────────────────────┘
```

- **学习通**：课程列表并发拉取 → 每门课作业 / 考试列表并发 → 未提交作业截止时间先查本地缓存（`courseId|detailPath`），未命中才并发取详情页（每门课上限 16 个）。
- **正方教务**：优先匹配当前学期 → 依次尝试最多 3 个学期 → 课表、考试、实践课一次同步。
- **完美校园**：SWAE 授权会话内并发拉取房间绑定、首页读数、充值记录与近两月逐日用量。
- **本机动态码（独立闭环，实验）**：自研 App 内完成短信登录与 TSM 取料/续期，纯本机生成动态二维码并每秒刷新，支持全屏展示、清除材料与前台自动续期；动态密钥不写盘、不联网。官方 App 已关闭时仍可取料出码，尚未验证校园闸机/收银台是否受理。
- **快递**：刷新在途 / 待取件包裹轨迹；到达驿站自动转「待取件」。

---

## 📖 接口逆向文档

仓库 `docs/` 记录了各平台协议的实测结论（域名、路径、参数、加密方式、返回结构、样例数据已脱敏）：

| 文档 | 内容 |
| --- | --- |
| [`docs/jw-api.md`](docs/jw-api.md) | 智慧莆院统一身份认证 SM2 + 滑块拼图、WebVPN 代理、正方教务课表 / 考试 / 空教室接口 |
| [`docs/chaoxing-api.md`](docs/chaoxing-api.md) | 学习通 `passport2` 登录（AES 表单）、课程、作业、考试、截止时间接口 |
| [`docs/wanxiao-api.md`](docs/wanxiao-api.md) | 完美校园短信登录（RSA + 3DES + campusSign）、智能水电 SWAE（AES-128-ECB 信封）授权与会话复用 |
| [`docs/wanxiao-qr-native.md`](docs/wanxiao-qr-native.md) | 完美校园动态码原生 TOTP / 串号掩码 / 零售 MAC 复原、Python 与 Kotlin 实现、真机取参及自研 App 联调边界 |
| [`docs/libtop-api.md`](docs/libtop-api.md) | 图书馆：智慧莆院 CAS 换 libtop token、超星发现馆藏检索、空间/房间/规则/时段与预约接口、我的预约与取消 |

`tools/reverse/` 为配套逆向工具箱：APK 拉取与反编译（`pull_apk.ps1`、`decompile.ps1`）、接口与字符串扫描（`find_endpoints.ps1`、`dex_strings.py`）、Frida Hook（`hook_http.js`、`hook_sign.js`、`hook_webview.js`、`dump_classes.js`）、mitmproxy 抓包分析（`mitm_capture.py`、`analyze_flows.py`、`wx_*.py`）、线上回归（`wanxiao_live_regression.py`）。详见 [`tools/reverse/README.md`](tools/reverse/README.md)。

---

## 🎬 宣传片

成品：`dist/PTU-promo-bgm.mp4`（1920×1080 · 30 fps · H.264 + AAC 192k · 33.6 s · 无旁白，纯配乐）。

- `promo/make_video_silent.py`：当前使用。6 个分镜（首页 → 课表 → 快递 → 校园生活 → 五套皮肤 → 品牌收尾），只留功能标签，不放中文旁白；配乐为 numpy 程序合成的城市流行 / 未来贝司节拍（92 BPM，pad + 808 bass + 鼓组 + 拨弦琶音）。
- `promo/make_video.py` + `promo/make_voice.ps1`：旧版带旁白 74 s 版本，保留脚本备用。

重新生成：`python promo/make_video_silent.py`（需要 Pillow、NumPy、ffmpeg）。

---

## 📦 发布与更新

- `dist/PTU-Campus-v2.0.0-test.apk`：**内部测试包**，与正式包相同的签名证书（v2.0.0 / versionCode 8），可覆盖升级已安装的正式版。包含独立账号智能水电同步（本人账号真机联调通过）、一卡通同步入口与独立动态码入口；一卡通 H5 token 仍在排查，动态码供料与部分页面仍需实测，不作为正式发布包。
- `dist/PTU-Campus-v2.0.0-source.zip`：**精简可构建源码快照**（v2.0.0，仅保留运行源码与构建所需文件：`app/src/main`、字体及 OFL 许可、Gradle Wrapper、构建脚本、README、LICENSE 和签名配置示例）。不含单元测试、截图、接口文档、CI、变更日志、正式签名密钥、口令、个人登录资料或抓包/反编译输出；签名配置请从 `keystore.properties.example` 复制后自行填写。
- `dist/PTU-Campus-v1.6.1-release.apk`：**当前发布版**，正式签名（v1.6.1 / 本地 versionCode 121），生活新增胖乖生活只读接入；CI 正式附件以 Release 页面为准。
- `dist/RELEASE_NOTES_v1.6.1.md`：v1.6.1 GitHub Release 正文（更新内容 + 安装包 SHA-256 + 构建验证 + 限制说明）。
- `dist/PTU-Campus-v1.6.0-release.apk`：上一发布版，正式签名（v1.6.0 / versionCode 120），Gemini UI 界面焕新；登录、同步、图书馆等业务协议与本地数据保持不变。
- `dist/RELEASE_NOTES_v1.6.0.md`：v1.6.0 GitHub Release 正文（更新内容 + 安装包 SHA-256 + 构建验证 + 限制说明）。
- `dist/PTU-Campus-v1.6.0-source.zip`：v1.6.0 源码快照（含运行源码、单元测试、接口文档、截图与 CI 配置；不含签名密钥、口令、个人数据与抓包/逆向产物）。
- `dist/PTU-Campus-v1.5.2-release.apk`：更早发布版，正式签名（v1.5.2 / versionCode 9），新增图书馆馆藏检索与空间预约，其余功能与 v1.5.1 一致。
- `dist/PTU-Campus-v1.5.2-source.zip`：v1.5.2 源码快照（含运行源码、单元测试、接口文档、截图与 CI 配置；不含签名密钥、口令、个人数据与抓包/逆向产物）。
- `dist/RELEASE_NOTES_v1.5.2.md`：v1.5.2 GitHub Release 正文（更新内容 + 安装包 SHA-256 + 构建验证 + 限制说明）。
- `dist/PTU-Campus-v1.5.1-release.apk`：**上一发布版**，正式签名（v1.5.1 / versionCode 7），课表独立底部页签、一次性加群提示，保留今日校园短信登录与完美校园动态码等改动。
- `dist/PTU-Campus-v1.5.1-debug.apk`：同一源码的 Debug 签名包，可直接安装。
- `dist/PTU-Campus-debug.apk`：最新 Debug 构建的固定文件名副本。
- `dist/RELEASE_NOTES_v1.5.1.md`：v1.5.1 GitHub Release 正文（更新内容 + 安装包 SHA-256 + 构建验证 + 限制说明）。
- `dist/PTU-Campus-v1.4.0-release.apk`、`dist/PTU-Campus-v1.4.0-debug.apk`、`dist/PTU-Campus-v1.4.0-src.zip` 为上一版正式包、Debug 包与精简源码包；`dist/PTU-campus-src.zip`、各旧版发布说明与安装包为历史产物，保留备查。
- `dist/PTU-promo-bgm.mp4`：无旁白配乐版宣传片成品。
- `dist/icon/`：新图标预览与 512/1024 PNG；`tools/brand/make_icon.py` 为图标生成源（晴空蓝渐变 + 白课表卡片 + 樱粉待办圆点，与默认皮肤 sky 同色系）。

### 发布流程（GitHub Actions）

- 推送到 `main` 或 Pull Request 时，`.github/workflows/android-release.yml` 运行 JVM 单元测试，并上传测试报告。
- 推送 `v*` 标签时，单测通过后由 Actions 使用仓库 Secrets（`RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）还原正式签名材料，执行 `assembleRelease`；`versionName` 取标签去掉前缀 `v`，`versionCode` 为 `100 + run_number`。工作流校验签名并发布 GitHub Release，Release 仅附一个正式签名的 `PTU-Campus-<tag>.apk`。
- 发布命令：`git push origin main`，随后 `git tag -a v1.6.1 -m "PTU Campus v1.6.1"` 与 `git push origin v1.6.1`。签名材料只在 CI 临时还原并在任务结束时删除。
- Release 正文参考 `dist/RELEASE_NOTES_v1.6.1.md`；CI 附件为当前标签源码的正式签名构建（`versionCode = 100 + run_number`），本地同时构建并核对包名、版本、签名证书与 SHA-256。`dist/` 下的产物不入库，仅供复核。

---

## 🤝 贡献

欢迎 Issue 与 PR：新增数据源、修复平台协议变更、适配新机型 / Android 版本、补充单元测试。

1. Fork 并创建分支 `feat/xxx` 或 `fix/xxx`
2. 保持 `./gradlew :app:assembleDebug :app:testDebugUnitTest` 通过
3. 涉及解析逻辑的改动请补充纯函数单元测试（参考 `app/src/test/`）

---

## 📄 许可证

[MIT](LICENSE) © 2026 PTU Contributors
