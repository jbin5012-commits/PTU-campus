plugins {
    kotlin("multiplatform")
    id("com.android.library")
}

kotlin {
    androidTarget {
        compilations.all { kotlinOptions.jvmTarget = "17" }
    }
    // Kotlin/Native 只对 iOS 产物有意义。在 Linux/Windows 上注册 iOS target 会让
    // KGP 去解析 kotlin-native-prebuilt-linux-x86_64；那个坐标由 KGP 往项目里注入的
    // ivy 仓库提供，与 settings.gradle.kts 的仓库模式冲突，CI 上表现为配置阶段即失败
    // （或 PREFER_SETTINGS 下的 "Could not find :kotlin-native-prebuilt-..."）。
    // 因此只在 macOS 上注册 iOS target：Android 构建与 JVM 单测完全不需要它。
    if (System.getProperty("os.name").startsWith("Mac", ignoreCase = true)) {
        iosX64()
        iosArm64()
        iosSimulatorArm64()
    }

    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        // SM2 单测用 BouncyCastle 反向解密当参照物；它只出现在 JVM 单测里，
        // 不会进入 commonMain，也不影响 iOS framework 的依赖面。
        val androidUnitTest by getting {
            dependencies {
                implementation("org.bouncycastle:bcprov-jdk18on:1.77")
            }
        }
    }
}

android {
    namespace = "com.ptu.campus.shared"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
