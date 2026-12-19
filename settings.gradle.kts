pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    // Kotlin/Native 在需要下载编译器分发时会往项目里加一个 ivy 仓库，
    // FAIL_ON_PROJECT_REPOS 会把这当成配置错误（"repository 'ivy' was added by
    // build file 'shared/build.gradle.kts'"），导致所有 Gradle 任务在 CI 上直接失败。
    // 依赖来源仍以这里为准，项目级仓库只是被降级忽略。
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "PTUCampus"
include(":app")
include(":shared")
