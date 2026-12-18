# 更新日志

本项目版本号遵循语义化版本；Android `versionCode` 随版本递增。

## v1.5.1 — 2026-12-18

**课表单独放到下面了，顺便喊同学们进群聊聊**

### 看课表，少绕两步

- 底下那排按钮多了个「课表」，点一下就能看一周的课。以前从首页、学习页、教务页点课表也能进去，现在都走同一个地方，底部导航一直都在，不会再进到一个没有底栏的页面里找不着北。
- 左边每节课都写着第几节、几点到几点，右边按星期排课。连着上几节的课会占满那几格，比如第 6–8 节就是一大块，几点下课一眼就看出来了。
- 课名、教室、老师都写在课块里，颜色也重新调过，浅色和深色都能看清。不是这周上的课会变淡，标上「非本周」；已经上完的、还没开课的不会跑出来占地方。
- 切周、回本周、校历、加课删课、冲突提示和课程详情都还在，原来怎么用现在还怎么用。

### 同学，来群里坐坐

- 新版推送后，会给大家弹一次加群提示，QQ 交流群是 **586395070**。这个提示按返回键或者点外面都关不掉，只能点「知道了」；点过就记住了，以后不会再自动弹出来烦你。
- 群里主要聊新版、报 Bug、提需求，也会说修到哪里了。来催更或者单纯来吐槽都行，进群备注「PTU」就好。

### 以前修好的，这次也带着

- 上一轮修好的今日校园短信验证码登录也在这个包里：验证码登录、Cookie 自动保存都还在；图形验证码取不到时不会一直乱刷，旧登录晚到的响应也不会盖掉刚保存的新登录。完美校园 / 水电相关的改动也一并保留。

### 这个包验过了

- 全量 22 个测试类、195 条单元测试通过，0 失败。这次给课表加了测试：本周的课怎么排、不是本周的课什么时候该露脸、两个占位撞一起听谁的，还有四套主题下字和底色够不够清楚；完美校园本机动态码的 TOTP、密钥存储和 TSM 协议解析也由本地单元测试覆盖。
- `versionName 1.5.1` / `versionCode 7`。正式包签名没变，模拟器上看过浅色和深色课表；没有拿真同学的账号去测短信登录。更完整的说明和校验值在发布说明里。

## v1.5.0 — 2026-12-18

**今日校园：短信验证码登录并自动保存，修复图形验证码连续报错**

### 今日校园登录

- 登录区默认使用手机号 + 短信验证码；登录成功后加密保存今日校园 Cookie 并立即刷新登录态，不需要再填统一身份认证密码。先校验会话再换取 `MOD_AUTH_CAS`，只保存脱敏后的会话字段；短信验证码不落盘，成功登录后清除图片验证码，Cookie 更新时清除验证码输入。
- Cookie 持久化改用同步提交并检查结果；写入失败会明确提示，不会显示「已保存」的假成功。短信登录后旧的 IAP 密码不保留，避免后台自动用失效凭据登录。
- CAS 续签只在当前 Cookie 仍属于该客户端最近一次已保存值时写回；旧客户端在登录切换后晚到的响应不会覆盖刚保存的新凭据。
- 保留统一身份认证（IAP）和手动 Cookie 作为备用方式；获取验证码与登录使用串行互斥，连续点击不会并发刷新。
- 修复图形验证码获取：校验图片魔数而非轻信状态码；仅对网络异常或 5xx 自动重试一次，429 / 404 / 非图片响应不再空转；验证码错误或过期只换一次新会话并保留真实错误，不再递归连续请求。取图失败时页面仍显示「获取验证码」入口，可手动恢复。

### 测试与版本

- 新增 `CpdailyAuthFlowTest`：使用本地 MockWebServer 覆盖图形码失败与单次重试、短信发送脱敏、登录错误码、会话校验与三入口 Cookie 换取；短信登录端到端仅验证本地模拟协议，未使用真实账号或短信实测。
- `versionName 1.5.0` / `versionCode 6`；全量 **15 个测试类 132 条 JVM 单元测试通过**。

### CI 稳定性

- `HotPathPerfTest` 的严格加速阈值改为本地受控环境可选门槛（`PTU_PERF_ENFORCE=true`）；CI 默认仍校验四项热路径的正确性并输出 `PERF_BENCH`，避免共享 runner 的调度与 JIT 抖动造成计时假红。

## v1.4.0 — 2026-12-18

**今日校园自动查寝 + 四套主题 + 热路径性能与交互优化**

### 今日校园（自动查寝）

- 新增 `cpdaily/` 模块：验证码登录 / Cookie 导入、任务列表与详情拉取、签到提交（AES-128-CBC / DES-CBC 协议来自 `cpl-sign` 的 first_v4）；凭据以 Android Keystore 加密落盘。
- `CpdailyManager` / `CpdailyAutoService`：可配置签到时间窗、预热时间、窗口内轮询间隔、随机延迟上下限、提交抖动半径、完成后停止；失败按原因分类退避；任务已签 / 无感定位 / 相册图片与照片池轮换；历史记录上限 200 条。
- 前台服务 + 开机恢复；Android 13+ 通知权限在页面内申请；登录、任务操作与配置错误就地提示。
- 页面 `CpdailyScreen`：「今日校园 · 自动查寝」入口，实时倒计时、状态与实时任务列表；今日校园测试 `CpdailyModuleTest` 覆盖加密向量、调度、任务解析、定位抖动与配置编解码。

### 四套主题

- `Theme.kt` 的 `UI_STYLES` 提供四套：**晴空蓝**（`sky`）、**学院红**（`campus`）、**奶油手账**（`mochi`）、**朱砂丹青**（`crane`）；深浅色、通知与弹窗跟随当前主题。
- `PtuTheme` 用 `remember(dark, p)` 缓存配色方案与 `Typography`，避免每次组合重建。

### 今日校园热路径优化（`CpdailyProtocol.kt`）

- `callerWid` / `safeAccount` 的正则与字符集提升为单实例常量；`isDetailSigned`、照片 / 风险关键字等集合不再每次调用分配。
- `parseTime` 新增有上限（1024 条）的 `ConcurrentHashMap` 记忆化：轮询中反复出现的任务起止时间直接命中缓存，不再重复尝试 `DateTimeFormatter`，秒级 / ISO 写法也不再每轮付出异常开销。解析失败不缓存。
- `inTimeWindow` 复用常量 `HHmm` 格式化器构造提示。
- 实测（`HotPathPerfTest`，Windows x64 JVM，warmup 3000、20000 次取 5 轮中位数）：重复解析 ISO 秒级时间并判定窗口 `16,455.0 ns → 58.9 ns`（**279.5×**）；普通空格秒级 `5,088.6 ns → 98.0 ns`（**51.9×**）；`callerWid` 正则 `1364.1 ns → 259.3 ns`（**5.3×**）；`safeAccount` `809.2 ns → 467.3 ns`（**1.7×**）。超过 100× 的是 ISO 秒级时间缓存的重复解析场景，不是全应用所有路径都达到 100×。
- 如实说明：本轮未把整库代码量减半；`CpdailyScreen` 为可读性和交互拆分为多个组件，行数 596 → 655，性能收益主要在协议热路径与缩略图缓存，未做真机端到端帧率测量。详见 `docs/v1.4-optimization.md`。

### 今日校园界面与交互优化（`CpdailyScreen.kt`）

- 页面改为固定顶栏 + `LazyColumn` 按需渲染，任务项使用稳定 key；新增空任务状态卡片，通知权限在页面内申请。
- `StatusCard` 倒计时每秒刷新；`AccountCard` 输入框支持键盘下一项 / 完成并自动收键盘，验证码图按 challenge 缓存，Cookie 可直接粘贴。
- `ScheduleCard` 数字字段统一过滤非数字输入，就地校验最小 / 最大延迟，设置项用 `remember` 正确重置。
- 照片池改用 `LazyRow`；缩略图加入 64 项 `LruCache` 并按尺寸 `inSampleSize` 解码；历史展示限制为最近 14 条；时间格式化缓存复用。

### 测试与版本

- `versionName 1.4.0` / `versionCode 5`。
- `HotPathPerfTest` 新增；`AgendaRegressionTest` 更新为四套主题顺序断言。全量 **14 个测试类 120 条 JVM 单元测试通过**。
- 文档：新增 `docs/v1.4-optimization.md`；README 更新四主题、今日校园模块、测试数量与产物说明。

## v1.3.0 — 2026-12-18

**完美校园改纯跳转（不再互踢）+ 课表节次时间可自定义**

### 完美校园：只跳转，不登录

- 应用不再向完美校园发任何登录 / 同步请求，账号会话完全归官方 App，两边不会互相踢下线。
- 页面改为 6 行一键直达：一卡通充值、校园码 / 付款码、扫一扫、水电缴费 / 云缴费、绑定 / 解绑校园卡、完美校园首页。
- 跳转三级降级：官方深链（`wanxiao://17wanxiao.com?page=…`）→ 官方 App 启动 Activity → 应用商店下载页（未安装时）。
- 深链清单（官方 5.8.36 dex 实测）：`chargeMoney` 充值、`virtualEcard` 校园码、`bindEcard` 绑卡；`payway` 需要订单 data 不走。**扫一扫 / 生活缴费没有公开 page 名**，这两行拉起官方首页并在副标题写明入口位置，未编造 page 名。
- 新增 `wanxiao/WanxiaoJump.kt`：`WanxiaoDestination` 枚举 + `WanxiaoLauncher.open()`（`resolveActivity` 判空、非 Activity 补 `NEW_TASK`）。
- `AndroidManifest.xml` 的 `<queries>` 补 `VIEW` + `wanxiao` scheme，否则 Android 11+ 上解析恒为 null。
- 一卡通页重写：顶部「去充值」「校园码」，下面只读展示最近一次同步的余额与流水；没有缓存就提示，不再提供登录入口。
- 身份码页的校园码按钮统一走 `WanxiaoLauncher`。
- 删除：登录卡、deviceId 输入、短信登录、云缴费下单、逐日用量、同步按钮、`Route.Scan` / `Route.CashDesk`。数据层 `WanxiaoClient` / `AutoSync` / `WanxiaoEnergyClient` 保留但不再触发（未登录直接跳过）。
- `net/WanxiaoSwae.kt` 兼容响应信封 `jmData`：未授权 / 缺客户编码时线上返回该字段，原来只认 `encryptData` 会解析失败。

### 课表：节次时间自定义 + 自动顺延

- `AppData.periodTimes: List<String>`（元素 `"08:30-09:15"`，下标 0 = 第 1 节），随其余数据一起落盘；旧存档读到空列表自动回落默认值，无需迁移。
- `util/TimeUtils.kt` 新增：`periodTable` / `periodCount` / `periodStrings` / `minutesOf` / `formatHm` / `shiftHm` / `encodePeriod` / `decodePeriod` / `applyPeriodEdit`；`periodTime` / `periodStart` / `periodEnd` / `courseTimeLabel` / `currentOrNext` 全部支持传入 `AppData`。
- 接入点：课表网格时间列与行数、课程详情、首页今日课表、今日日程、空教室的当前节次与节次标签、5 个桌面小组件（今日 / 日程 / 周视图 / 明日 / 下一节）。
- 新课表面板「节次时间」：10 行起止可编辑；改开始时间 = 本节时长不变 + 后面各节整体顺延；只改结束时间 = 本节时长变化 + 后面同样顺延；单节倒挂即时提示、不落盘；带恢复默认。
- 实测：第 1 节 `08:30 → 08:00` 后十节全部 −30 分钟、每节仍 45 分钟，保存后写盘与网格显示一致。

### 其他

- `versionName 1.3.0` / `versionCode 4`。
- 文档：`docs/wanxiao-api.md` 第 8 节（深链清单、实测日志、`queries` 依赖、官方 App 在 x86_64 模拟器崩溃原因）；新增 `docs/timetable-periods.md`。

### 未做 / 待验证

- 完美校园水电免登录读余额：已实测服务端必须持有 H5 会话（无 cookie 返回 `客户编码不能为空`），token 只读导入方案未接入界面。
- 水表蓝牙近场抄表：未验证。

## v1.2.0 — 2026-12-18

**双主题 UI 重做 + 通知主题化**

### 界面

- 旧的五套皮肤（晴空蓝 / 樱粉 / 水墨书香 / 暮光紫 / 学院红）收敛为两套完整重做的设计：
  - **晴空蓝**（默认，`sky`）：蓝白玻璃拟态，淡蓝渐变底 + 磨砂玻璃卡片 + 蓝色主色。
  - **学院红**（`campus`）：红白撞色，淡红渐变底 + 白色卡片 + 红色主色。
- 旧皮肤 ID 自动归并：`sakura` / `ink` / `dusk` / `campus` → `campus`，其余 → `sky`，升级不丢设置。
- 新增玻璃拟态组件库 `ui/Glass.kt`：`GlassCard`、`GlassButton`、`GlassIconButton`、`GlassDivider`，以及插画组件 `PagodaScene`、`BlossomBranch`、`ParcelIllustration`、`WeatherGlyph`、`TintedIcon`。
- 首页、学习、快递、生活、我的页面改用玻璃组件重排；首页新增可展开天气面板 `WeatherPanel`，快递页新增淡蓝 Hero 卡与「查看取件码」入口，我的页新增外观选择页 `StylePicker`（两列渐变预览卡，点选即生效）。
- 深色模式：两套设计各有独立深色配色（深蓝夜空 / 深棕红），不是简单反色。

### 通知

- 新增 `notify/NotifTheme.kt`：解析当前 `themeMode` + `uiStyle`（`system` 跟随系统夜间模式），用 `RemoteViews` 构建自定义通知卡片。
- 新增 `res/layout/notif_card.xml`、`notif_card_big.xml`；`res/drawable/notif_bg_{sky,campus}_{light,dark}.xml`、`notif_action_{sky,campus}_{light,dark}.xml`。
- 通知卡片：主题渐变圆角背景、主题渐变应用图标、胶囊操作按钮。
- 覆盖实时同步常驻通知、校园网认证常驻通知、作业 / 考试到期提醒（`ReminderReceiver`）。
- 切换皮肤或深浅色后立即重绘：`AppViewModel.setTheme / setUiStyle` 调用 `RealtimeSyncService.refreshTheme()` 与 `CampusNetService.refreshTheme()`；同步循环每轮检测主题变化并刷新。
- 公告弹窗 `NoticeSheet.kt` 重写为玻璃卡片：主题渐变头图区 + 「校园公告」胶囊 + 可滚动正文 + 主题渐变确认按钮。

### 壁纸与修复

- 晴空蓝 / 学院红内置壁纸重做渐变与柔光斑；学院红壁纸不再绘制拱门线条。
- 壁纸缓存改为 `LruCache`（上限 32 MB），无自定义壁纸时不再空跑解码协程。
- 修复深色模式下外观预览卡白字白底：`StylePicker` 文字固定深色。
- 「我的 → 壁纸」一行改为 5 个等宽缩略图 + 自定义入口。
- 单测 12 个测试类、102 条全部通过。

### 发布物

- `PTU-Campus-v1.2.0-release.apk`（正式签名，versionCode 3）
- `PTU-Campus-v1.2.0-debug.apk`（Debug 签名，同源码）
- `ptu-campus-src.zip`（精简源码）

## v1.1.0 — 2026-12-18（本地构建，未发布到 GitHub）

### 新增

- **一卡通**：完美校园一卡通余额、消费流水查询（`net/YktClient.kt`、`ui/screens/YktScreen.kt`）。
- **云缴费**：完美校园电费 / 水费在线缴费下单（`net/CloudPayClient.kt`），呼起官方收银台。
- **成绩查询**：教务成绩页（`ui/screens/GradesScreen.kt`）。
- **首页天气**：Open-Meteo 免密钥接口，莆田校区坐标，失败走本机缓存（`net/WeatherClient.kt`）。
- **今日日程**：首页聚合今日课程 / 待办 / 考试（`ui/screens/DailyAgenda.kt`）。
- **远程公告**：从仓库根目录 `announcement.json` 拉取，6 小时内不重复，支持强制公告与按 id 已读去重（`net/AnnouncementChecker.kt`）。
- **应用内更新**：检查 GitHub Releases `releases/latest`，语义化版本比较，应用内下载 APK 并调起系统安装器（`net/UpdateChecker.kt`、`ui/UpdateDialog.kt`）。
- **用户协议与隐私政策**：首次启动同意流程（`ui/Agreement.kt`、`assets/agreement.txt`、`assets/privacy.txt`）。
- **崩溃日志**：未捕获异常落盘，可在「我的 → 崩溃日志」查看 / 复制 / 清空（`util/CrashLog.kt`）。
- **取件码快捷条小组件**：4×1，桌面直接看码。

### 其他

- 新图标（晴空蓝渐变 + 白课表卡片 + 樱粉待办圆点）与无旁白配乐宣传片。
- 新增 GitHub Actions 发布流水线 `.github/workflows/android-release.yml`（单测 → 正式签名构建 → 创建 GitHub Release）。
- 单测扩充到 12 个测试类、102 条。

## v1.0.0 — 2026-12-17

- 首个版本：课表、作业、考试、空教室、快递、完美校园水电、校园网自动认证、NFC 读卡、身份码 / 付款码、6 款桌面小组件、五套皮肤。
