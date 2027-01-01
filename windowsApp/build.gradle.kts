// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 交付的 windowsApp 构建脚本**提案**（放在 packaging/windows/ 下，不直接占 windowsApp/build.gradle.kts，
// 因为模块级构建文件由 MainAgent 合并五路依赖后定稿）。
// 合并方式：MainAgent 以本文件为底，叠加 AI-1/3/4/5 的依赖与源集配置。
// 工具链按补充口径锁死：Kotlin 2.1.0 / Gradle 9.0.0 Wrapper / JDK 17 / Compose Desktop 1.7.3 / JCEF 132。
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

dependencies {
    implementation(project(":core"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // ★ 图标：不要改回 compose.materialIconsExtended —— 完整包 36MB（5000+ 图标），
    //   本项目只用到其中一小部分。libs/material-icons-extended-trimmed-1.7.3.jar 是按实际引用裁出的。
    //   新增/删除图标后需重新生成：见 BUILD.md「图标裁剪包」一节。
    implementation(files("libs/material-icons-extended-trimmed-1.7.3.jar"))

    // 多平台版 lifecycle（Compose Desktop 可用 viewModel()）
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.8.4")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")

    // Room -> 纯 JDBC SQLite（AI-5 存储层使用；裁剪版只含 Windows 原生库）
    implementation(files("libs/sqlite-jdbc-3.47.1.0-win.jar"))
    // Android 内置 org.json 的 JVM 等价物
    implementation("org.json:json:20240303")
    // 主题种子色（AI-5 主题域使用；material-color-utilities 无公开仓库坐标，本地 jar）
    implementation(files("libs/material-color-utilities-1.0.0.jar"))

    // JavaFX MediaView 兜底播放器：JFXPanel 经 SwingPanel 嵌入 Compose。
    // 版本跟随 jvmToolchain(17)；发布目标只有 Windows，直接用 :win classifier。
    implementation("org.openjfx:javafx-base:17.0.13:win")
    implementation("org.openjfx:javafx-graphics:17.0.13:win")
    implementation("org.openjfx:javafx-media:17.0.13:win")
    implementation("org.openjfx:javafx-swing:17.0.13:win")

    // GFM Markdown 渲染（GitHub README / 更新说明）。必须停留在 0.33.x ——
    // 0.34.0 起改用 Compose 1.8+ 的 BasicText 签名，与 Compose Multiplatform 1.7.3 二进制不兼容。
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.33.0")

    // DASH 合轨 / MP4 重封装（AI-4 mux 域使用；纯 Java，无原生库）
    implementation("org.mp4parser:muxer:1.9.56") {
        exclude(group = "junit", module = "junit")
    }

    // 浏览器 Cookie 一键导入（DPAPI 解密 Chromium 系加密 Cookie）/ Win32 托盘菜单 / 系统代理
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    // 内嵌 Chromium 登录（JCEF 132），jcefmaven 负责原生库装载
    implementation("me.friwi:jcefmaven:132.3.1") {
        // jogl/gluegen 只服务 OSR 离屏渲染；本项目用窗口态浏览器，排除省约 5.4MB。
        // ★ 若将来改用 OSR，必须去掉这两条排除。
        exclude(group = "me.friwi", module = "jogl-all")
        exclude(group = "me.friwi", module = "gluegen-rt")
    }
    // 原生库只在开发运行（gradle run）时从 classpath 取；发布包由打包脚本用 JcefNativesPacker
    // 重打成 app\jcef-natives.tar.gz（裁语言包），首次使用由 JcefNativesInstaller 解开。
    implementation("me.friwi:jcef-natives-windows-amd64:jcef-1770317+cef-132.3.1+g144febe+chromium-132.0.6834.83")

    // tar.gz 读写：CEF 原生库发布包
    implementation("org.apache.commons:commons-compress:1.27.1")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

kotlin {
    jvmToolchain(17)
}

// ---- 版本号单一来源：仓库根 version.txt（MainAgent 维护；jpackage/便携包/安装包/应用内版本全部由它派生）----
val versionLines = rootProject.file("version.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }
val appVersion = versionLines.firstOrNull().orEmpty()
require(appVersion.matches(Regex("""\d+(\.\d+)*"""))) { "version.txt 内容非法: '$appVersion'" }
val appIsPreview = versionLines.drop(1).firstOrNull()?.let { line ->
    when (line.substringAfter('=', "").trim()) {
        "1" -> true
        "0" -> false
        else -> line.lowercase() in setOf("preview", "beta")
    }
} ?: false

// 生成 Kotlin 常量（关于页/更新检查用；UpdateChecker 归 AI-5）
val generateAppVersion by tasks.registering {
    val outDir = layout.buildDirectory.dir("generated/appVersion/kotlin")
    val version = appVersion
    val isPreview = appIsPreview.toString()
    outputs.dir(outDir)
    inputs.property("version", version)
    inputs.property("isPreview", isPreview)
    doLast {
        val pkgDir = outDir.get().asFile.resolve("com/yunx/desktop")
        pkgDir.mkdirs()
        pkgDir.resolve("AppVersion.kt").writeText(
            """
            |package com.yunx.desktop
            |
            |/** 由根目录 version.txt 生成，请勿手改 */
            |internal const val APP_VERSION = "$version"
            |
            |/** 是否为预览版（version.txt 第二行 Beta=1） */
            |internal const val APP_IS_PREVIEW = $isPreview
            |""".trimMargin() + "\n"
        )
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(generateAppVersion)

// ---- 遮罩选位器 EXE 打进 jar 资源 ----
// picker\PositionPicker.cs 由 portable-package.ps1 用 csc 编到仓库根 build\ 下，
// 这里作为资源塞进 jar 的 yunx\ 前缀；运行期由 platform/shell/PositionPicker.kt 释放到 %TEMP% 再执行。
tasks.named<ProcessResources>("processResources") {
    val pickerExe = rootProject.layout.projectDirectory.file("build/YunX-PositionPicker.exe")
    from(pickerExe) { into("yunx") }
}

tasks.withType<Test> {
    useJUnit()
    jvmArgs("-Dfile.encoding=UTF-8", "-Dsun.jnu.encoding=UTF-8")
}

// 编译 packaging/windows/native/darkmode.cpp → build/native/darkmode.dll（托盘原生菜单暗色桥接层）
val nativeSrcDir = rootProject.file("packaging/windows/native")
val nativeOutDir = layout.buildDirectory.dir("native").get().asFile
val darkModeSrc = File(nativeSrcDir, "darkmode.cpp")
val darkModeOut = File(nativeOutDir, "darkmode.dll")

fun findMsvcVcvars(): File? {
    val roots = listOf(
        "C:/Program Files/Microsoft Visual Studio/2022",
        "C:/Program Files (x86)/Microsoft Visual Studio/2022",
        "C:/Program Files/Microsoft Visual Studio/2019",
        "C:/Program Files (x86)/Microsoft Visual Studio/2019"
    )
    for (root in roots) {
        val f = File(root)
        if (!f.isDirectory) continue
        val editions = f.listFiles() ?: continue
        for (ed in editions) {
            val bat = File(ed, "VC/Auxiliary/Build/vcvars64.bat")
            if (bat.isFile) return bat
        }
    }
    return null
}

val compileDarkMode by tasks.registering(Exec::class) {
    val vcvars = findMsvcVcvars()
    inputs.file(darkModeSrc)
    outputs.file(darkModeOut)
    doFirst { nativeOutDir.mkdirs() }
    if (vcvars != null) {
        commandLine(
            "cmd", "/c",
            "call \"${vcvars.absolutePath}\" >nul && " +
                "cl /nologo /utf-8 /LD \"${darkModeSrc.absolutePath}\" " +
                "/Fe:\"${darkModeOut.absolutePath}\" " +
                "/Fo:\"${nativeOutDir.absolutePath}\\\\\" " +
                "/link /NOENTRY kernel32.lib user32.lib"
        )
    } else {
        commandLine(
            "g++", "-shared", "-o", darkModeOut.absolutePath,
            darkModeSrc.absolutePath, "-lkernel32", "-luser32"
        )
    }
}

// 开发运行（:windowsApp:run）时把 DLL 目录并入 java.library.path
tasks.withType<JavaExec> {
    dependsOn(compileDarkMode)
    val jvmBin = File(System.getProperty("java.home"), "bin").absolutePath
    systemProperty("java.library.path", "${nativeOutDir.absolutePath};$jvmBin")
}

// 导出全部运行时依赖 jar 到 build/exportLibs（供便携版打包脚本使用）
// ★ 排除 jcef 原生包：发布包改用 JcefNativesPacker 重打的 jcef-natives.tar.gz。
tasks.register<Sync>("exportRuntimeLibs") {
    from(configurations.runtimeClasspath) { exclude("jcef-natives-*.jar") }
    into(layout.projectDirectory.dir("build/exportLibs"))
}

// 单独导出 jcef 原生包，供打包脚本重打成 tar.gz
tasks.register<Sync>("exportJcefNatives") {
    from(configurations.runtimeClasspath) { include("jcef-natives-*.jar") }
    into(layout.projectDirectory.dir("build/jcefNatives"))
}

compose.desktop {
    application {
        // Main.kt（主窗口/导航/启动绑定）由 MainAgent 合并时提供；
        // 启动早期须调用 DesktopPlatformBindings.bindAll(...) + PlatformContext.init()。
        mainClass = "com.yunx.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Exe)
            // sqlite-jdbc 反射加载 java.sql.Driver；jdk.httpserver 是预览本地回环代理；
            // jdk.unsupported.desktop 是 JavaFX/Swing 互操作；jdk.accessibility 是 AccessBridge 启动模块 ——
            // jdeps 都探测不到，漏了它们安装包里的预览/启动会失败。
            modules("java.sql", "java.naming", "jdk.httpserver", "jdk.unsupported.desktop", "jdk.accessibility")
            windows { perUserInstall = true }
            // 产物沿用 YunX-Desktop 命名：AUMID（YunX.Desktop）/数据目录（.yunx-desktop）/旧版升级兼容
            packageName = "YunX-Desktop"
            packageVersion = appVersion
            description = "YunX-Unified - netdisk share-link parser and high-speed downloader (Windows)"
            vendor = "YunX-Unified"
            copyright = "Copyright (C) 2026 YunX-Unified contributors (AGPL-3.0)"
        }
    }
}
