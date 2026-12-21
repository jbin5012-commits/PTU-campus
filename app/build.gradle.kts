import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---- 正式签名：取项目根目录的 keystore.properties（该文件与 keystore 均不入库）----
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) {
        keystorePropsFile.inputStream().reader(Charsets.UTF_8).use { load(it) }
    }
}
val releaseStoreFileText = keystoreProps.getProperty("storeFile").orEmpty().trim()
val releaseStoreFile = releaseStoreFileText.takeIf { it.isNotEmpty() }?.let { rootProject.file(it) }
val releaseStorePassword = keystoreProps.getProperty("storePassword").orEmpty()
val releaseKeyAlias = keystoreProps.getProperty("keyAlias").orEmpty().trim()
// PKCS12 keystore 的 key 密码通常与 store 密码一致，缺省时自动复用 storePassword
val releaseKeyPassword = keystoreProps.getProperty("keyPassword").orEmpty().ifEmpty { releaseStorePassword }
val hasReleaseKeystore = keystorePropsFile.isFile &&
    releaseStoreFile != null && releaseStoreFile.isFile &&
    releaseStorePassword.isNotEmpty() && releaseKeyAlias.isNotEmpty()

android {
    namespace = "com.ptu.campus"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ptu.campus"
        minSdk = 26
        targetSdk = 35
        // CI 用运行编号递增，保证每次发布都能升级安装。
        // 1.6.1 的 GitHub Actions 正式包是 123（100 + run_number），本地默认值需高于它才能覆盖升级。
        // 已发布的 v1.6.4 由 Actions 以 100 + run_number 构建（v1.6.2 为 125，v1.6.4 为 127），
        // 本地默认值取 129，保证任何本地正式包都能覆盖已发布的 v1.6.4。
        versionCode = (providers.gradleProperty("versionCode").orNull ?: "129").toInt()
        versionName = providers.gradleProperty("versionName").orNull ?: "1.7.0"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // R8：代码压缩 + 资源压缩（字体瘦身带来的收益单独计量，这里只算 R8 的增益）。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 发布包只走正式签名；没有 keystore 时仍可用 debug 与 release 构建，但 assembleRelease 会明确失败。
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // BouncyCastle 只用了 SM2 轻量 API：后量子算法（pqc）与证书路径审查（x509）
        // 的 .properties 资源合计约 1.3 MB，运行期永远不会被读取，直接从包里排除。
        resources.excludes += "/org/bouncycastle/pqc/**"
        resources.excludes += "/org/bouncycastle/x509/**"
    }
}

tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" || it.name == "packageRelease" }.configureEach {
    doFirst {
        if (!hasReleaseKeystore) {
            throw GradleException("Release 需要正式签名配置：请在项目根目录创建 keystore.properties（参考 keystore.properties.example）；否则无法发布。")
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
    // 胖乖生活设备二维码：应用内相机预览 + 分析（不跳系统相机）。
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    // 手机端 L2 加密身份认证（与校园网登录页同方法）。
    implementation("org.bouncycastle:bcprov-jdk18on:1.77")
    // 悠洗订单的微信支付：官方 OpenSDK（本地 AAR，来自 Maven Central com.tencent.mm.opensdk:wechat-sdk-android:6.8.44）。
    implementation(files("libs/wechat-sdk-android-6.8.44.aar"))
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // 单测在 JVM 上跑；用 org.json 替代 Android.jar 里的 stub，实现真实解析。
    testImplementation("org.json:json:20240303")
}
