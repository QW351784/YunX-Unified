@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

/*
 * YunX (云析) - Unified Windows Desktop shell.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import com.yunx.core.account.FileAccountStore
import com.yunx.core.cloud.CloudPlatform
import com.yunx.core.cloud.CloudProviderFactory
import com.yunx.core.cloud.CloudSettingsReader
import com.yunx.core.github.GitHubMirror
import com.yunx.core.settings.YunXServices
import com.yunx.core.github.GitHubTokenStore
import com.yunx.desktop.features.desktop.bridge.BrowserBridgeServer
import com.yunx.desktop.features.desktop.clipboard.ClipboardLinkController
import com.yunx.desktop.features.desktop.clipboard.ClipboardLinkDetector
import com.yunx.desktop.features.desktop.clipboard.ClipboardLinkPopup
import com.yunx.desktop.features.desktop.components.BrowserHookDialogWindow
import com.yunx.desktop.features.desktop.components.DesktopMotion
import com.yunx.desktop.features.desktop.components.DesktopMotionPolicy
import com.yunx.desktop.features.desktop.components.FadeAlertDialog
import com.yunx.desktop.features.desktop.components.GlobalSnackbarHost
import com.yunx.desktop.features.desktop.components.OverlayDialogHost
import com.yunx.desktop.features.desktop.components.PermanentVerticalScrollbar
import com.yunx.desktop.features.desktop.components.SnackbarController
import com.yunx.desktop.features.desktop.components.SnackbarKind
import com.yunx.desktop.features.desktop.login.JcefLoginService
import com.yunx.desktop.features.desktop.preview.PreviewService
import com.yunx.desktop.features.github.GitHubSignInDialog
import com.yunx.desktop.features.cloud.CloudDriveScreen
import com.yunx.desktop.features.cloud.DesktopCloudViewModel
import com.yunx.desktop.features.download.DownloadScreen
import com.yunx.desktop.features.parse.DesktopYunXApp
import com.yunx.desktop.features.settings.SettingsScreen
import com.yunx.desktop.features.upload.DesktopFileDialog
import com.yunx.desktop.features.upload.UploadScreen
import com.yunx.desktop.features.parse.createDesktopCoreClient
import com.yunx.desktop.platform.DesktopPlatformBindings
import com.yunx.desktop.platform.PlatformContext
import com.yunx.desktop.platform.fs.DesktopActions
import com.yunx.desktop.platform.log.PlatformLog
import com.yunx.desktop.platform.prefs.SettingsBridge
import com.yunx.desktop.platform.shell.DarkMode
import com.yunx.desktop.platform.shell.PositionPicker
import com.yunx.desktop.platform.shell.RenderApiChooser
import com.yunx.desktop.platform.shell.SingleInstance
import com.yunx.desktop.platform.shell.TrayManager
import com.yunx.desktop.platform.shell.Win32PopupMenu
import com.yunx.desktop.platform.shell.WindowFx
import com.yunx.desktop.platform.shell.WindowsTitleBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Frame
import java.io.File

// ---- 窗口 / 关闭行为设置键（契约键名：windowPosition / closeBehavior / renderBackend）----
private const val KEY_CLOSE_BEHAVIOR = "closeBehavior"
private const val KEY_WINDOW_POSITION = "windowPosition"
private const val KEY_RENDER_BACKEND = "renderBackend"
private const val CLOSE_ASK = "ask"
private const val CLOSE_EXIT = "exit"
private const val CLOSE_TRAY = "tray"
private const val POS_LAST = "last"
private const val POS_CUSTOM = "custom"
private const val POS_TOP_LEFT = "topLeft"
private const val POS_TOP_RIGHT = "topRight"
private const val POS_BOTTOM_LEFT = "bottomLeft"
private const val POS_BOTTOM_RIGHT = "bottomRight"
private const val POS_CENTER = "center"
private const val MISC_LAST_POSITION = "window_last_position"
private const val MISC_CUSTOM_POSITION = "window_custom_position"
private const val WINDOW_TITLE = "云析 YunX-Desktop"

/**
 * 桌面端入口（MainAgent 合并域：主窗口壳装配）。
 *
 * 启动顺序严格按 AI-2《交付说明》§3.2：
 * 1) 偏好工厂兜底（AI-5 FilePreferencesFactory 存在时才启用）；
 * 2) 单实例锁；3) 渲染后端；4) 平台绑定 [DesktopPlatformBindings.bindAll]；
 * 5) [PlatformContext.init]；6) 代理/HTTP2 装配；
 * 7) 暗色菜单桥 + 托盘 + 桥接服务 + JCEF 后台预热 + GitHub 镜像测速。
 */
fun main() {
    installPreferencesFactoryFallback()

    // 单实例：第二个实例把已有窗口拉到前台后直接退出（避免共用 cache/jcef 导致 CEF 互相杀进程）
    if (!SingleInstance.acquire()) {
        SingleInstance.focusExistingWindow()
        return
    }

    // 渲染后端：环境变量 > 设置 renderBackend > 老旧显卡自动检测
    val softwareRendering = applyRenderBackend()
    applyMotionPolicy(softwareRendering)

    // 统一账号存储：认证备份、网盘 Provider 与解析页共用同一份 accounts.json
    val desktopAccountStore = FileAccountStore(
        File(File(System.getProperty("user.home"), ".yunx").apply { mkdirs() }, "accounts.json")
    )
    // AI-5 统一服务装配；把 SettingsStore / DiagnosticLog 绑定到 AI-2 桌面平台接缝
    val yunxServices: YunXServices = DesktopYunXServices.create(desktopAccountStore)
    DesktopStrings.catalog = yunxServices.strings
    DesktopPlatformBindings.bindAll(
        diagnosticLog = yunxServices.diagnosticLog,
        settingsBackend = object : SettingsBridge.KeyValueBackend {
            override fun getString(key: String): String = yunxServices.settings.get(key)
            override fun putString(key: String, value: String) { yunxServices.settings.set(key, value) }
        }
    )
    PlatformContext.init()
    runCatching {
        DesktopLegacyStartup.run(yunxServices)?.let { report ->
            PlatformLog.i("YunX-Migrate", "旧 Windows 数据迁移：导入 ${report.totalImported} 个账号，失效 ${report.totalInvalid} 个，schema ${report.schemaFromVersion}→${report.schemaToVersion}")
        }
    }
    DesktopPlatformBindings.applyNetworkSettings()

    // 全局兜底：任何线程未捕获异常都进统一日志，避免 GUI 进程静默消失
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        PlatformLog.e("YunX-Crash", "未捕获异常（线程 ${thread.name}）", error)
    }

    // 原生暗色菜单桥必须在创建任何窗口之前调用
    runCatching { DarkMode.enable() }

    // 诊断模式：--jcef-smoke 走内嵌浏览器冒烟（沿用参考版开关，便于真机验收）
    if (System.getProperty("yunx.jcefSmoke") == "1" || System.getProperty("YUNX_JCEF_SMOKE") == "1") {
        JcefLoginService.warmUp()
        println("JCEF warm-up requested")
        return
    }

    Runtime.getRuntime().addShutdownHook(Thread {
        runCatching { BrowserBridgeServer.stop() }
        runCatching { JcefLoginService.shutdown() }
    })

    // 浏览器插件本机回环桥（127.0.0.1:37021-37030）
    runCatching { BrowserBridgeServer.start() }
        .onFailure { PlatformLog.w("YunX-Bridge", "启动浏览器插件桥失败：${it.message}") }

    application {
        val scope = rememberCoroutineScope()
        val coreClient = remember { createDesktopCoreClient(accountStore = desktopAccountStore) }
        val cloudRegistry = remember { CloudProviderFactory.registry(coreClient.accountStore) }
        val cloudSettings = remember {
            object : CloudSettingsReader {
                override fun getBoolean(key: String, default: Boolean): Boolean {
                    val raw = yunxServices.settings.get(key)
                    return raw.ifEmpty { default.toString() }.toBooleanStrictOrNull() ?: default
                }
                override fun getString(key: String, default: String): String =
                    yunxServices.settings.get(key).ifEmpty { default }
            }
        }
        val cloudVm = remember { DesktopCloudViewModel(cloudRegistry, cloudSettings, { "default" }, desktopAccountStore) }
        var cloudSubTab by remember { mutableStateOf(0) }
        var cloudUploadPlatform by remember { mutableStateOf(CloudPlatform.QUARK) }
        val uploadDialog = remember {
            object : DesktopFileDialog {
                override fun pickFiles(allowMultiple: Boolean): List<String> {
                    val dialog = java.awt.FileDialog((null as Frame?), DesktopStrings.t("desktop_upload_pick_title", "选择要上传的文件"), java.awt.FileDialog.LOAD)
                    dialog.isMultipleMode = allowMultiple
                    dialog.isVisible = true
                    return dialog.files?.map { it.absolutePath }.orEmpty()
                }
            }
        }
        var rootTab by remember { mutableStateOf(0) }
        var mainWindow by remember { mutableStateOf<Frame?>(null) }
        var closeRequested by remember { mutableStateOf(false) }
        var suppressCloseRequest by remember { mutableStateOf(false) }
        var showCloseDialog by remember { mutableStateOf(false) }

        val splashMode = System.getenv("YUNXPC_SPLASH") == "1"
        val windowErrorHandler = remember {
            object : WindowExceptionHandler {
                override fun onException(exception: Throwable) {
                    PlatformLog.e("YunX-Window", "窗口异常（未弹窗）：${exception.message}", exception)
                }
            }
        }

        val startupPosition = SettingsBridge.getString(KEY_WINDOW_POSITION) ?: POS_LAST
        val windowState = remember {
            WindowState(
                size = DpSize(1120.dp, 780.dp),
                position = when (startupPosition) {
                    POS_TOP_LEFT -> WindowPosition(Alignment.TopStart)
                    POS_BOTTOM_LEFT -> WindowPosition(Alignment.BottomStart)
                    POS_CENTER -> WindowPosition(Alignment.Center)
                    POS_TOP_RIGHT -> WindowPosition(Alignment.TopEnd)
                    POS_BOTTOM_RIGHT -> WindowPosition(Alignment.BottomEnd)
                    else -> WindowPosition.PlatformDefault
                }
            )
        }

        fun saveWindowPosition() {
            val frame = mainWindow ?: return
            if (frame.extendedState and Frame.MAXIMIZED_BOTH != 0) return
            runCatching {
                PlatformContext.miscPrefs.put(MISC_LAST_POSITION, "${frame.x},${frame.y}")
            }
        }

        fun exitWithFade() {
            saveWindowPosition()
            val frame = mainWindow
            if (frame != null) WindowFx.fadeOutThen(frame) { kotlin.system.exitProcess(0) }
            else kotlin.system.exitProcess(0)
        }

        fun minimizeToTray() {
            saveWindowPosition()
            suppressCloseRequest = true
            mainWindow?.isVisible = false
            scope.launch {
                delay(50)
                suppressCloseRequest = false
            }
        }

        Window(
            onCloseRequest = { if (!suppressCloseRequest) closeRequested = true },
            title = WINDOW_TITLE,
            state = windowState
        ) {
            androidx.compose.runtime.SideEffect {
                mainWindow = window as? Frame
                runCatching { window.exceptionHandler = windowErrorHandler }
                ClipboardLinkController.mainWindow = mainWindow
            }

            LaunchedEffect(Unit) {
                val frame = window as? Frame
                if (startupPosition == POS_LAST) {
                    restoreWindowPosition(frame, PlatformContext.miscPrefs.get(MISC_LAST_POSITION, null))
                } else if (startupPosition == POS_CUSTOM) {
                    restoreWindowPosition(frame, PlatformContext.miscPrefs.get(MISC_CUSTOM_POSITION, null))
                }
                if (splashMode) frame?.let { WindowFx.scheduleFadeIn(it) }
            }

            // 关闭行为：exit 直接退出；tray 隐藏到托盘；ask 弹确认框
            LaunchedEffect(closeRequested) {
                if (!closeRequested) return@LaunchedEffect
                closeRequested = false
                when (SettingsBridge.getString(KEY_CLOSE_BEHAVIOR) ?: CLOSE_ASK) {
                    CLOSE_EXIT -> exitWithFade()
                    CLOSE_TRAY -> minimizeToTray()
                    else -> showCloseDialog = true
                }
            }

            // 托盘：左键恢复主窗口，右键 Win32 原生菜单（暗色跟随系统）
            LaunchedEffect(Unit) {
                val icon = TrayManager.loadTrayIcon() ?: return@LaunchedEffect
                TrayManager.install(
                    image = icon,
                    onLeftClick = { DesktopActions.bringWindowToFront(mainWindow) },
                    onRightClick = { x, y ->
                        DarkMode.refresh()
                        val cmd = Win32PopupMenu.show(
                            items = listOf(DesktopStrings.t("desktop_tray_show", "显示主窗口") to 1, "-" to 0, DesktopStrings.t("desktop_tray_quit", "退出") to 2),
                            x = x,
                            y = y
                        )
                        when (cmd) {
                            1 -> {
                                mainWindow?.isVisible = true
                                DesktopActions.bringWindowToFront(mainWindow)
                            }
                            2 -> exitWithFade()
                        }
                    }
                )
            }

            // 窗口可见后再做重活：JCEF 原生库解包/初始化、GitHub 镜像测速
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    runCatching { JcefLoginService.warmUp() }
                    runCatching { GitHubMirror.ensureFresh() }
                }
            }

            // 暗色标题栏跟随系统
            val darkTheme = isSystemInDarkTheme()
            LaunchedEffect(darkTheme) {
                runCatching { WindowsTitleBar.applyToAllWindows(darkTheme) }
            }

            YunXTheme(darkTheme) {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        TabRow(selectedTabIndex = rootTab) {
                            listOf(
                                DesktopStrings.t("desktop_tab_parse", "解析与账号"),
                                DesktopStrings.t("desktop_tab_cloud", "网盘与上传"),
                                DesktopStrings.t("desktop_tab_download", "下载中心"),
                                DesktopStrings.t("desktop_tab_settings", "设置"),
                                DesktopStrings.t("desktop_tab_desktop", "桌面能力"),
                            ).forEachIndexed { index, title ->
                                Tab(
                                    selected = rootTab == index,
                                    onClick = { rootTab = index },
                                    text = { Text(title) }
                                )
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (rootTab == 0) {
                                DesktopYunXApp(coreClient)
                            } else if (rootTab == 1) {
                                Column(Modifier.fillMaxSize()) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(DesktopStrings.t("desktop_sub_cloud", "个人网盘"), DesktopStrings.t("desktop_sub_upload", "上传")).forEachIndexed { index, title ->
                                            if (index == cloudSubTab) Button(onClick = { cloudSubTab = index }) { Text(title) }
                                            else OutlinedButton(onClick = { cloudSubTab = index }) { Text(title) }
                                        }
                                    }
                                    if (cloudSubTab == 0) {
                                        CloudDriveScreen(
                                            vm = cloudVm,
                                            modifier = Modifier.weight(1f),
                                            onUpload = { platform -> cloudUploadPlatform = platform; cloudSubTab = 1 },
                                            onThumbnail = { url -> url?.let { DesktopActions.openUrl(it) } },
                                        )
                                    } else {
                                        UploadScreen(
                                            registry = cloudRegistry,
                                            platform = cloudUploadPlatform,
                                            accountId = "default",
                                            dialog = uploadDialog,
                                            onPlatformChange = { cloudUploadPlatform = it },
                                            onUploaded = { count ->
                                                if (cloudUploadPlatform == cloudVm.platform) cloudVm.refresh()
                                                SnackbarController.show(DesktopStrings.f("desktop_uploaded_count", "已上传 %1\$s 个文件", count), SnackbarKind.Success)
                                            },
                                            onMessage = { msg -> SnackbarController.show(msg, SnackbarKind.Warning) },
                                        )
                                    }
                                }
                            } else if (rootTab == 2) {
                                DownloadScreen(onBack = { rootTab = 0 })
                            } else if (rootTab == 3) {
                                SettingsScreen(
                                    services = yunxServices,
                                    onExternalRoute = { route ->
                                        when (route) {
                                            "ENGINES", "EXPERIMENTAL", "DEBUG", "THREADS" -> rootTab = 2
                                        }
                                    },
                                    isWindows = true,
                                )
                            } else {
                                DesktopHome(
                                    onRequestClose = { closeRequested = true },
                                    onPickCustomPosition = {
                                        val frame = window as? Frame
                                        if (frame != null) {
                                            val scale = frame.graphicsConfiguration.defaultTransform.scaleX.toFloat()
                                            Thread {
                                                val picked = PositionPicker.pick(
                                                    boxWidth = frame.width,
                                                    boxHeight = frame.height,
                                                    initialX = frame.x,
                                                    initialY = frame.y,
                                                    scale = scale,
                                                    colorRgb = 0x6750A4,
                                                    reduceMotion = softwareRendering ||
                                                        DesktopMotionPolicy.reducedMotion
                                                )
                                                if (picked != null) {
                                                    PlatformContext.miscPrefs.put(
                                                        MISC_CUSTOM_POSITION,
                                                        "${picked.x},${picked.y}"
                                                    )
                                                    SettingsBridge.putString(KEY_WINDOW_POSITION, POS_CUSTOM)
                                                    runCatching { frame.setLocation(picked.x, picked.y) }
                                                }
                                            }.start()
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // 剪贴板分享链接监听 + 弹窗
                    ClipboardLinkDetector()
                    ClipboardLinkPopup()

                    // 全局 Snackbar 与覆盖层弹窗宿主
                    GlobalSnackbarHost()
                    OverlayDialogHost()

                    // 关闭确认（ask）
                    if (showCloseDialog) {
                        FadeAlertDialog(
                            visible = true,
                            onDismissRequest = { showCloseDialog = false },
                            title = { Text(DesktopStrings.t("desktop_close_title", "关闭云析？")) },
                            text = { Text(DesktopStrings.t("desktop_close_body", "可以让应用继续在系统托盘中运行，下载与浏览器接管不受影响。")) },
                            confirmButton = {
                                OutlinedButton(onClick = {
                                    showCloseDialog = false
                                    minimizeToTray()
                                    SnackbarController.show(DesktopStrings.t("desktop_tray_minimized", "已最小化到托盘"), SnackbarKind.Info)
                                }) { Text(DesktopStrings.t("desktop_tray_min", "最小化到托盘")) }
                            },
                            dismissButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { showCloseDialog = false }) { Text(DesktopStrings.t("desktop_cancel", "取消")) }
                                    Button(onClick = {
                                        showCloseDialog = false
                                        exitWithFade()
                                    }) { Text(DesktopStrings.t("desktop_tray_quit", "退出")) }
                                }
                            }
                        )
                    }
                }
            }
        }

        // 浏览器插件劫持下载的询问弹窗（独立置顶小窗，与主窗口平级）
        BrowserHookDialogWindow()
    }
}

/** 桌面首页：AI-2 平台能力的统一入口面板（其余业务页由 AI-1/3/4/5 合并后接入导航）。 */
@Composable
private fun DesktopHome(
    onRequestClose: () -> Unit,
    onPickCustomPosition: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var signedIn by remember { mutableStateOf(GitHubTokenStore.hasToken()) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var closeBehavior by remember { mutableStateOf(SettingsBridge.getString(KEY_CLOSE_BEHAVIOR) ?: CLOSE_ASK) }
    var windowPosition by remember { mutableStateOf(SettingsBridge.getString(KEY_WINDOW_POSITION) ?: POS_LAST) }
    var clipboardEnabled by remember { mutableStateOf(SettingsBridge.clipboardSuggestEnabled) }
    var engineBusy by remember { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf(PreviewService.engineKind()) }
    var mirrorState by remember { mutableStateOf(GitHubMirror.snapshot.value) }

    LaunchedEffect(Unit) {
        GitHubMirror.snapshot.collect { mirrorState = it }
    }

    LaunchedEffect(Unit) {
        // 消费剪贴板弹窗「打开」请求：等解析页合并后改为跳转解析页
        while (true) {
            delay(400)
            val d = ClipboardLinkController.consumeOpen()
            if (d != null) {
                SnackbarController.show(
                    "已识别 ${ClipboardLinkController.platformName(d.parsed)} 链接：${d.text.take(48)}",
                    SnackbarKind.Info
                )
            }
        }
    }

    val scrollState = rememberScrollState()
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(start = 24.dp, top = 24.dp, bottom = 24.dp, end = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("云析 YunX-Desktop", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "版本 $APP_VERSION · 统一工程（第二路：桌面端能力 + GitHub + 浏览器插件）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onRequestClose) { Text("关闭窗口") }
            }

            FeatureCard(icon = Icons.Outlined.Cloud, title = "GitHub 全链路") {
                Text(if (signedIn) "账号状态：已登录（Token 已加密存储）" else "账号状态：未登录")
                Text(
                    "镜像模式：${SettingsBridge.githubMirrorMode}" +
                        (mirrorState.probes.filter { it.ok }
                            .maxByOrNull { it.speedBps ?: -1L }
                            ?.let { " · 最快：${it.prefix}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!signedIn) {
                        Button(onClick = { showGitHubDialog = true }) { Text("登录 GitHub") }
                    } else {
                        OutlinedButton(onClick = {
                            GitHubTokenStore.setToken(null)
                            signedIn = false
                            SnackbarController.show("已退出 GitHub 登录", SnackbarKind.Info)
                        }) { Text("退出登录") }
                    }
                    OutlinedButton(onClick = {
                        GitHubMirror.refresh()
                        SnackbarController.show("正在测速 5 个 GitHub 镜像…", SnackbarKind.Info)
                    }) { Text("刷新镜像测速") }
                }
            }

            FeatureCard(icon = Icons.Outlined.Memory, title = "桌面预览 / 引擎") {
                Text(
                    "预览引擎：$engineStatus · ffplay " +
                        (if (PreviewService.ffplayAvailable()) "可用" else "未安装") +
                        (if (PreviewService.hasPrivateInstall()) "（私有目录）" else "")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !engineBusy, onClick = {
                        engineBusy = true
                        scope.launch {
                            val result = PreviewService.downloadEngine()
                            engineBusy = false
                            result.onSuccess {
                                engineStatus = PreviewService.engineKind()
                                SnackbarController.show("FFmpeg 引擎已就绪", SnackbarKind.Success)
                            }.onFailure {
                                SnackbarController.show("引擎下载失败：${it.message}", SnackbarKind.Error)
                            }
                        }
                    }) { Text(if (engineBusy) "下载中…" else "下载 / 更新 FFmpeg 引擎") }
                    OutlinedButton(enabled = PreviewService.hasPrivateInstall(), onClick = {
                        if (PreviewService.uninstallEngine()) {
                            engineStatus = PreviewService.engineKind()
                            SnackbarController.show("已卸载私有目录中的 FFmpeg 引擎", SnackbarKind.Info)
                        }
                    }) { Text("卸载引擎") }
                }
            }

            FeatureCard(icon = Icons.Outlined.Link, title = "浏览器插件桥") {
                Text(
                    if (BrowserBridgeServer.isRunning) "本机回环桥已启动（127.0.0.1:${BrowserBridgeServer.port}）"
                    else "本机回环桥未启动"
                )
                Text(
                    "MV3 扩展监听 127.0.0.1:37021-37030 自动发现；接管弹窗、归还 + 5 分钟冷却均由桥接层处理。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FeatureCard(icon = Icons.Outlined.Tune, title = "桌面行为") {
                Text("关闭窗口时", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(CLOSE_ASK to "每次询问", CLOSE_TRAY to "最小化到托盘", CLOSE_EXIT to "直接退出").forEach { (value, label) ->
                        FilterChip(
                            selected = closeBehavior == value,
                            onClick = {
                                closeBehavior = value
                                SettingsBridge.putString(KEY_CLOSE_BEHAVIOR, value)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("启动位置", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        POS_LAST to "上次位置",
                        POS_CENTER to "居中",
                        POS_TOP_LEFT to "左上",
                        POS_BOTTOM_RIGHT to "右下"
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = windowPosition == value,
                            onClick = {
                                windowPosition = value
                                SettingsBridge.putString(KEY_WINDOW_POSITION, value)
                            },
                            label = { Text(label) }
                        )
                    }
                    OutlinedButton(onClick = {
                        windowPosition = POS_CUSTOM
                        onPickCustomPosition()
                    }) { Text("遮罩选位") }
                }

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("剪贴板分享链接弹窗", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "主窗口失焦时复制网盘分享链接自动右下角弹窗（可在下方开关）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = clipboardEnabled,
                        onCheckedChange = {
                            clipboardEnabled = it
                            SettingsBridge.clipboardSuggestEnabled = it
                        }
                    )
                }
            }
            }

            // 右侧常驻滚动条
            PermanentVerticalScrollbar(
                state = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
        }
    }

    if (showGitHubDialog) {
        GitHubSignInDialog(
            onDismiss = { showGitHubDialog = false },
            onSignedIn = {
                showGitHubDialog = false
                signedIn = true
                SnackbarController.show("GitHub 登录成功", SnackbarKind.Success)
            }
        )
    }
}

@Composable
private fun FeatureCard(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun YunXTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme(), content = content)
}

// ---- 启动期辅助 ----

/** 偏好工厂兜底：AI-5 的 FilePreferencesFactory 在类路径上时才切换为本地文件偏好 */
private fun installPreferencesFactoryFallback() {
    if (!System.getProperty("java.util.prefs.PreferencesFactory").isNullOrBlank()) return
    val candidates = listOfNotNull(
        System.getenv("YUNX_PREFS_FACTORY")?.takeIf { it.isNotBlank() },
        "com.yunx.core.storage.FilePreferencesFactory"
    )
    val found = candidates.firstOrNull { runCatching { Class.forName(it) }.isSuccess }
    if (found != null) System.setProperty("java.util.prefs.PreferencesFactory", found)
}

/** 应用渲染后端，返回是否软件渲染 */
private fun applyRenderBackend(): Boolean {
    val os = System.getProperty("os.name", "").lowercase()
    if (!os.contains("win")) return false
    val configured = SettingsBridge.getString(KEY_RENDER_BACKEND)?.takeIf { it.isNotBlank() && it != "auto" }
    val api = System.getenv("YUNXPC_RENDER_API")?.takeIf { it.isNotBlank() }
        ?: configured?.uppercase()
        ?: RenderApiChooser.chooseWindows()
    PlatformLog.i("YunX-Render", "渲染后端：$api")
    System.setProperty("skiko.renderApi", api)
    return api.equals("SOFTWARE", true)
}

/** 把动效降级状态写进 AI-2 的 DesktopMotion 策略对象 */
private fun applyMotionPolicy(softwareRendering: Boolean) {
    val setting = SettingsBridge.getString("reduceMotion")?.toBooleanStrictOrNull() ?: false
    val reduced = softwareRendering || setting
    DesktopMotionPolicy.reducedMotion = reduced
    DesktopMotion.scale = if (reduced) 0f else 1f
}

private fun restoreWindowPosition(frame: Frame?, saved: String?) {
    if (saved.isNullOrBlank()) return
    val parts = saved.split(',')
    if (parts.size != 2) return
    val x = parts[0].trim().toIntOrNull() ?: return
    val y = parts[1].trim().toIntOrNull() ?: return
    val onScreen = runCatching {
        java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            .screenDevices.any { it.defaultConfiguration.bounds.contains(x, y) }
    }.getOrDefault(true)
    if (!onScreen) return
    runCatching { frame?.setLocation(x, y) }
}
