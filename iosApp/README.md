# PTU Campus · iOS（原生 SwiftUI MVP）

这是 PTU Campus 的 **原生 iOS 新客户端**：使用 SwiftUI 编写界面，通过 Kotlin Multiplatform（KMP）的 `Shared` 静态 framework 复用少量纯 Kotlin 规则。它**不是** Android APK 的包装或转换产物，也不复用 Android 的 Compose / Service / WebView 页面。

> **状态（2026-12-20）**：原生 SwiftUI 客户端源码已覆盖 Android v1.6.2 的在线服务模块：教务系统（SM2 登录 / 成绩 / 考试 / 课表导入）、学习通（登录 / 课程作业 / 考试）、今日校园（待办 / 手动签到）、图书馆、完美校园（余额 / 水电）、快递查询、空教室、校园网 Portal 认证。共享层 `:shared:testDebugUnitTest` **249 项**、Android 回归 `:app:testDebugUnitTest` **340 项**均通过，`:app:assembleDebug` 打包成功。**仍未在 macOS 上运行 `xcodegen generate`、Xcode 构建、Kotlin/Native 编译或模拟器/真机，Swift 源码未经编译器类型检查**。逐模块差异与不迁能力见 [迁移矩阵](../docs/ios-porting-matrix.md)；请不要把本文当作"iOS 已编译通过"的说明。

> **界面（V2）**：五个页面（今天 / 日程 / 待办 / 服务 / 我的）已按 V2 设计稿用原生 SwiftUI 重做，代码在 `PTUCampus/V2/`，入口是 `RootView` 的界面版本开关（可随时切回 V1）。设计基线、文件清单、取舍与未验证事项见下文 [V2 界面](#v2-界面原生重做)。

## 快速开始（需要 macOS）

前置：macOS、Xcode 16 或兼容版本、JDK 17+、[XcodeGen](https://github.com/yonaskolb/XcodeGen)。当前 Gradle 配置下通常还需要 Android SDK Platform 35。

```bash
# 仓库根目录
sh gradlew :shared:iosSimulatorArm64Test --console=plain   # Apple Silicon；Intel 用 :shared:iosX64Test

# 安装 XcodeGen（未安装时）
brew install xcodegen

# 生成并打开 Xcode 工程
cd iosApp
xcodegen generate
open PTUCampus.xcodeproj
```

在 Xcode 中选择 `PTUCampus` scheme 与一台 iPhone 模拟器（iOS 16+）后运行。首次构建会由 `preBuildScripts` 调用 Gradle 的 `:shared:embedAndSignAppleFrameworkForXcode` 生成 `Shared.framework`，耗时可能较长。

真机运行：打开 target `PTUCampus` → *Signing & Capabilities* → 勾选 *Automatically manage signing* → **Team 选择自己的 Personal Team** 即可；工程不写死团队、不带证书或描述文件。免费 Personal Team 的应用 **7 天后过期**，需要重新安装；模拟器不需要签名。

完整步骤、签名说明、常见故障和验收清单见 [docs/ios-build.md](../docs/ios-build.md)。

## 目录

```
iosApp/
├── project.yml                    # XcodeGen 工程规格（工程的事实来源）
├── .gitignore                     # 忽略 Xcode 用户数据 / DerivedData；不忽略 .xcodeproj
├── README.md                      # 本文件
└── PTUCampus/
    ├── PTUCampusApp.swift         # @main，注入 AppStore 与 NotificationManager
    ├── RootView.swift             # 五个标签页与启动恢复
    ├── HomeView.swift             # 首页摘要、下一节课、近期待办
    ├── TimetableView.swift        # 周课表、课程卡、课程编辑器、导入
    ├── StudyView.swift            # 作业/考试/待办区、添加与编辑
    ├── ParcelsView.swift          # 包裹/取件码、Code128 展示
    ├── SettingsView.swift         # 学期、通知、备份/恢复、关于
    ├── AppStore.swift             # 本地状态、JSON 持久化与业务动作
    ├── Models.swift               # 课程/任务/包裹模型 Codable 映射
    ├── Theme.swift                # 颜色与节次时间表
    ├── NotificationManager.swift  # 本地通知授权与调度
    ├── Services/ServicesHubView.swift  # 校园服务入口（路由 + 可用性）
    ├── V2/                        # V2 新界面（五页 + 设计基线 + 路由 + 模型派生）
    ├── Features/Jw/               # 教务：SM2 登录、成绩 / 考试 / 课表
    ├── Features/Chaoxing/         # 学习通：登录、作业 / 考试同步
    ├── Features/Cpdaily/          # 今日校园：待办、手动签到
    ├── Features/Library/          # 图书馆：登录、借阅、检索
    ├── Features/Wanxiao/          # 完美校园：余额、水电
    ├── Features/CampusNet/        # 校园网 Portal 认证
    ├── Features/Parcels/          # 快递查询、取件码
    ├── Features/Classroom/        # 空教室
    ├── Info.plist                 # 显示名 PTU Campus、Bundle 变量、仅竖屏等
    └── Assets.xcassets/           # AppIcon（1024，取自仓库 dist）与 AccentColor
```

`PTUCampus.xcodeproj` 尚未在仓库中生成，**不要提交** `xcuserdata/` 或 `DerivedData/`。`project.yml` 是事实来源；手工改 `.xcodeproj` 会在下次 `xcodegen generate` 时被覆盖。

## 工程配置要点（`project.yml`）

| 项 | 值 |
| --- | --- |
| 工程 / 产品名 | `PTUCampus` |
| Bundle ID | `com.ptu.campus` |
| 平台 / 最低系统 | iOS 16.0，仅 iPhone（`TARGETED_DEVICE_FAMILY = 1`），仅竖屏 |
| Swift | Swift 5 语言模式 |
| 版本 | 营销版本 `1.6.2`、build `1`（对齐 Android v1.6.2 基线，**不代表功能对等**） |
| 签名 | `CODE_SIGN_STYLE = Automatic`，`DEVELOPMENT_TEAM` 留空 |
| 共享模块 | `Shared.framework`，静态 framework，`baseName = "Shared"` |
| Framework 搜索路径 | `$(SRCROOT)/../shared/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)` |
| 链接参数 | `-framework Shared` |
| 脚本沙箱 | `ENABLE_USER_SCRIPT_SANDBOXING = NO` |
| Debug | `ONLY_ACTIVE_ARCH = YES` |
| 构建前脚本 | `cd "$SRCROOT/.."` → `/bin/sh "$SRCROOT/../gradlew" :shared:embedAndSignAppleFrameworkForXcode` |

`Info.plist` 没有配置 ATS 放行、相机/相册/定位用途说明或签名 entitlements；首版只用纯文本剪贴板（`UIPasteboard`）、本地通知（`UserNotifications`）和本地文件/`UserDefaults`，这些不需要额外 plist 权限说明。以后新增相机、相册、NFC 等功能时再按最小必要补 `NSCameraUsageDescription` 等 key。

## V2 界面（原生重做）

`PTUCampus/V2/` 是这次重做的界面，**不改网络、登录、同步与缓存**，只换壳与信息组织；V1 页面文件原样保留，随时可以切回去。

| 文件 | 内容 |
| --- | --- |
| `V2Design.swift` | 设计基线：动态色（浅 / 深两套）、字号阶、圆角与触控尺寸、卡片 / 玻璃、通用行与空状态 |
| `V2Chrome.swift` | 浮起玻璃底栏（70 pt、五等分、选中蓝胶囊 220 ms）、页面骨架、搜索框、分段控件 |
| `V2Shell.swift` | 五页外壳：切换标签不重建页面，保留滚动位置与筛选 |
| `V2Router.swift` | 跨页跳转请求（切标签、打开某一周、切待办筛选、直接打开某个服务） |
| `V2Model.swift` | 节次时间表、一节课、跨日跨周找下一节、待办摘要、服务目录（含首页常用项） |
| `TodayPage.swift` | 今天：课程状态卡、常用服务一行四项、最新动态三行、全局搜索与提醒 |
| `SchedulePage.swift` | 日程：周次切换、工作日 / 整周五列七列、跨节次课程块与冲突并排、本周不上列表 |
| `TodoPage.swift` | 待办：两张摘要卡、已逾期 / 时间待定、全部 / 考试 / 作业、最近四项与查看全部 |
| `ServicesPage.swift` | 服务：身份卡、四列两行八项、查寝 / 宿舍水电 / 洗衣设备快捷查询、搜索与常用项编辑 |
| `IdentityCard.swift` | 身份卡：390∶219、左侧暗部承载昵称与脱敏账号、右侧蓝紫玻璃光带、两个等宽玻璃按钮；**底图与配色都可自由更换**（相册选图或四种配色） |
| `ProfilePage.swift` | 我的：资料卡与编辑、外观三段即时生效、四个关联账号状态点、立即同步、同步设置、成绩查询与个性化设置 |

切换入口：**我的 → 个性化设置 → 界面版本**（`经典（V1）` / `新版（V2）`），值存 `UserDefaults["ptu.ui.revision"]`，两套界面共用同一份 `AppStore` 数据。

原则与取舍：

- 参考图只用来确定层级与间距；日期、课程、头像、账号、数量全部来自本机真实数据，界面里没有贴图、没有英文副标题、没有任何写死的示例文案。
- 没有真数据时给可理解的空状态或错误重试，不伪造成功；未接入的能力（洗衣设备、胖乖生活、扫码、身份码 / 付款码下发）在界面上明确写「未接入」并说明原因，不生成假二维码。
- 浮起底栏、顶部操作、身份卡两个按钮用玻璃；正文内容一律实色卡片。
- 触控区域 ≥ 44 pt，遵循动态字体与减少动态效果，深色模式全部走动态色。

**未验证**：本机没有 macOS / Xcode / Swift 工具链，V2 源码未经编译器类型检查、未运行、也没有截图；`xcodegen generate` 与模拟器验收需要在 macOS 上执行（见下文「快速开始」）。

## 已知限制

- 已实现：本地课表与周次、作业/考试/待办、包裹与取件码、备份/恢复、本地通知，以及上面八个在线服务模块（凭证存 Keychain，Cookie 存本机）。
- **明确不支持**：自动查寝后台（iOS 不允许长驻后台定时提交，只做待办 + 手动签到 + 提醒）、AppWidget 桌面小组件（无 iOS 等价物）、无障碍采集（身份码 / 付款码 / 跨 App 界面读取）。原因与替代方案见迁移矩阵和 App「设置 → 与 Android 版的能力差异」。
- 暂未实现：NFC 与相机扫码、通知深链、应用内自更新、自定义字体（V2 已支持浅色 / 深色 / 自动三档外观）。
- 不直接复用 Android APK；`shared/` 是纯 Kotlin 协议 / 规则层，网络、凭证、通知、UI 各平台自写。
- 逐模块差异与后续 M1/M2/M3 建议见 [docs/ios-porting-matrix.md](../docs/ios-porting-matrix.md)。
