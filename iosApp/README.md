# PTU Campus · iOS（原生 SwiftUI MVP）

这是 PTU Campus 的 **原生 iOS 新客户端**：使用 SwiftUI 编写界面，通过 Kotlin Multiplatform（KMP）的 `Shared` 静态 framework 复用少量纯 Kotlin 规则。它**不是** Android APK 的包装或转换产物，也不复用 Android 的 Compose / Service / WebView 页面。

> **状态（2026-12-19）**：原生 SwiftUI MVP 源码、工程配置、资源与文档已落盘。Windows 主机上已通过共享模块的 Android/JVM 单测（`shared` 7 个 commonTest）、Android 回归（`:app:testDebugUnitTest`，330 项）及 `:app:assembleDebug` / `:shared:assembleDebug` 打包；还做了 YAML/plist/Asset Catalog 检查与 11 个 Swift 文件的 tree-sitter 语法解析（0 error 节点，非类型检查）。**没有在 macOS 上实际运行过 `xcodegen generate`、Xcode 构建、Kotlin/Native 编译或模拟器/真机运行，Swift 源码也未经 Swift 编译器验证**。首版功能覆盖少于 Android v1.6.2，详见 [迁移矩阵](../docs/ios-porting-matrix.md)。请不要把本文当作“iOS 已编译通过”的说明。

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

## 已知限制（首版）

- 已实现的是本地 MVP：课表与周次、作业/考试/待办、手动包裹/取件码与 Code128、本地备份/恢复（可导入 Android AppData 备份的基础数据）、本地通知；不是 Android v1.6.2 的全量对等实现。
- 无账号登录、无同步；无自动查寝、无 NFC、无无障碍采集、无桌面小组件、无校园网自动认证、无相机扫码等 Android 专属能力。
- 不直接复用 Android APK；`shared/` 目前只包含少量纯 Kotlin 规则，不是完整业务层。
- 实际的 iOS 功能清单、与 Android 的逐模块差异及后续 M1/M2/M3 建议见 [docs/ios-porting-matrix.md](../docs/ios-porting-matrix.md)。
