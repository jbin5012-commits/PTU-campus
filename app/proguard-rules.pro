# PTU Campus — R8 keep 规则（v1.7.0 开始启用 code + resource shrinking）
#
# 原则：只保留「反射、动态加载、平台按名字实例化」这三类真正需要的东西，
# 其余交给 R8 收缩。每一条 keep 都要能说清为什么，避免为了「怕出事」把整个包保下来。
#
# 回归清单（每次改动本文件都要重跑一遍）：教务登录（SM2 加密）、学习通同步、
# 扫码识码、通知与提醒、桌面小组件、远程公告、应用内更新、备份恢复、
# NFC 读卡、校园网认证、胖乖只读查询、用户字体导入。

# ---------- 通用 ----------
# 崩溃日志要能对上行号，否则「最近崩溃摘要」只剩类名，诊断价值大打折扣。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# Kotlin 泛型签名 / 内部类信息：org.json、Gson 风格的反射读取依赖它。
-keepattributes Signature,InnerClasses,EnclosingMethod,AnnotationDefault

# Kotlin metadata：Compose 的合成 lambda 与协程状态机不依赖它，
# 但保留注解能避免 ktlint / 反射工具在 Release 包里读到残缺信息。
-keepattributes *Annotation*

# ---------- 平台组件 ----------
# 四大组件、JobService、AppWidgetProvider、TileService 由系统按类名实例化，
# 虽然 AAPT/R8 会从 AndroidManifest 里自动保留，显式写出可读性更好。
-keep class * extends android.app.Service { <init>(); }
-keep class * extends android.content.BroadcastReceiver { <init>(); }
-keep class * extends android.app.job.JobService { <init>(); }
-keep class * extends android.appwidget.AppWidgetProvider { <init>(); }
-keep class * extends android.service.quicksettings.TileService { <init>(); }
-keep class * extends android.app.Application { <init>(); }
# 微信支付回调页由微信按固定类名拉起。
-keep class com.ptu.campus.wxapi.WXPayEntryActivity { *; }

# ---------- BouncyCastle (SM2) ----------
# 教务登录用 org.bouncycastle 的轻量 API 做国密 SM2 加密：
# GMNamedCurves 是静态曲线表，SM2Engine 是纯计算，都不走反射，
# 因此只需要压掉「可选依赖缺失」的警告，不必整包保留。
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.awt.**

# ---------- ZXing ----------
# 直接调用扫码 API，无反射；dontwarn 掉只用于桌面/JavaSE 场景的可选类。
-dontwarn com.google.zxing.**

# ---------- OkHttp / Okio ----------
# 两个库自带 consumer rules，这里只保留 TLS 相关的平台可选类警告。
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.openjsse.**

# ---------- JSON ----------
# AppData 的序列化全部手写，不依赖反射，所以 org.json 不需要 keep。

# ---------- 调试信息 ----------
# 保留枚举的 name()/valueOf()：字体格式、同步状态等 key 会写进磁盘与备份文件，
# 一旦被混淆，老用户升级后读到的就是 a/b/c，会导致设置错乱。
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
