# 更新日志

本项目版本号遵循语义化版本；Android `versionCode` 随版本递增。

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
