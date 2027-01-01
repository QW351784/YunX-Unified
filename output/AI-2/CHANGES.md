# AI-2 交付说明｜桌面端能力 + GitHub + 浏览器插件（20%）

工程：`YunX-Unified`｜分支约定：`feat/stream-2-desktop`｜基线参考：`references/YunX-Desktop@04bdd5c`（v1.3.5）
口径：功能范围按《YunX五路并行任务分工（均分版）》AI-2 任务卡；平台边界/工具链/目录归属按《YunX-Unified分工说明》（补充件）。

## 0. 总览

- 交付 `files/` 共 **102 个文件**（Kotlin 76：core 14 + windowsApp 62；另有浏览器插件 12、打包/原生/构建脚本等）。
- **对 `androidApp/` 零文件改动**（补充口径硬规则 1）。Android 侧 GitHub 复用方式见 §3.1。
- 未改任何冻结公共契约（`core/api`）；`core/api` 文件本身由 MainAgent 维护，本包不含其副本。
- 所有新文件带 AGPL-3.0 头；移植文件保留上游版权语义（来源文件逐项见 §2）。
- 编译冒烟 + 37 项单测全绿（Kotlin 2.1.0 / JVM 17，见 TEST_REPORT.md）。

## 1. 目录布局（全部落在 AI-2 owner 目录内）

```text
files/
├─ core/src/jvmAndAndroidMain/kotlin/com/yunx/core/github/   # GitHub 共享实现（Android 与桌面共用，10 文件）
├─ core/src/jvmTest/kotlin/com/yunx/core/github/             # GitHub 单测（4 文件，:core:jvmTest 可跑）
├─ windowsApp/src/main/kotlin/com/yunx/desktop/
│  ├─ platform/                    # 桌面平台层（补充口径：平台能力只归 AI-2，收在 windowsApp/platform）
│  │  ├─ shell/                    # 托盘/Win32 菜单/深色桥/窗口动效/标题栏/渲染后端/单实例/位置选择
│  │  ├─ fs/                       # IFileDialog 原生对话框/Known Folder/explorer 定位/剪贴板读写
│  │  ├─ notify/                   # Toast 聚合通知/阻止休眠
│  │  ├─ net/                      # HttpClients（代理/HTTP2/诊断拦截器注入口）/SystemProxy
│  │  ├─ proc/                     # GopeedProcessHost（exe 子进程宿主）
│  │  ├─ crypto/                   # DpapiTokenCipher（GitHub Token 默认加密）
│  │  ├─ log/                      # PlatformLog（转发 AI-5 DiagnosticLog）
│  │  ├─ prefs/                    # SettingsBridge（读公共契约键，后端可注入 AI-5 SettingsStore）
│  │  ├─ tools/                    # JcefNativesPacker（打包期 CEF 原生库重打）
│  │  ├─ PlatformContext.kt        # 目录/便携版/杂项偏好门面
│  │  └─ DesktopPlatformBindings.kt# 启动绑定入口（MainAgent 合并后调用）
│  └─ features/
│     ├─ desktop/                  # JCEF 登录/Cookie 导入/预览引擎/浏览器桥/剪贴板弹窗/通用组件
│     └─ github/                   # GitHub 登录对话框/README GFM 图片镜像转换
├─ windowsApp/src/test/kotlin/...  # 桌面侧单测（5 文件）
├─ windowsApp/libs/                # 裁剪图标 jar / sqlite-jdbc-win / material-color-utilities（与参考一致）
├─ windowsApp/src/main/resources/platform_logos/github.png
├─ browser-extension/              # MV3 插件原样保留（与桥协议核对一致）
├─ launcher/Launcher.cs            # 便携版进程内 JVM 启动器（PreferencesFactory 类名改可配置）
├─ picker/PositionPicker.cs        # 主窗口位置遮罩选择器
├─ installer/                      # Inno Setup 脚本 + 中文语言包
└─ packaging/windows/              # portable/installer/jdk-setup 脚本、darkmode.cpp、图标、
                                   # windowsApp.build.gradle.kts（构建提案）、BUILD.md
```

## 2. 功能来源映射（任务卡逐条）

### 2.1 Windows 原生外壳（任务卡 1）
| 功能 | 交付文件 | 来源（references/YunX-Desktop） |
|---|---|---|
| 托盘 + Win32 原生菜单 | platform/shell/TrayManager.kt、Win32PopupMenu.kt | util/TrayManager.kt、util/Win32PopupMenu.kt |
| 深色菜单桥 darkmode.dll | platform/shell/DarkMode.kt + packaging/windows/native/darkmode.cpp + 构建提案 compileDarkMode 任务 | util/DarkMode.kt、desktop/native/darkmode.cpp、desktop/build.gradle.kts |
| 淡入淡出/窗口动效 | platform/shell/WindowFx.kt | util/WindowFx.kt |
| 渲染后端切换 | platform/shell/RenderApiChooser.kt | util/RenderApiChooser.kt |
| 主窗口位置 picker | platform/shell/PositionPicker.kt + picker/PositionPicker.cs | util/PositionPicker.kt、picker/ |
| 单实例/文件锁 | platform/shell/SingleInstance.kt | util/SingleInstance.kt |
| 自定义标题栏 | platform/shell/WindowsTitleBar.kt | util/WindowsTitleBar.kt |

说明：**关闭行为、启动位置、常驻滚动条**的装配点在桌面主窗口壳（Main.kt/MainScreen，MainAgent 合并域）；
平台原语与设置键（closeBehavior/windowPosition/renderBackend）已就位，主窗口按 SettingsBridge 读取装配即可。

### 2.2 文件/系统集成（任务卡 2）
| 功能 | 交付文件 | 来源 |
|---|---|---|
| IFileDialog 原生文件/目录对话框 | platform/fs/WindowsFilePicker.kt、WindowsFolderPicker.kt | util/同名 |
| Known Folder 下载目录、explorer /select 定位、剪贴板读写 | platform/fs/DesktopActions.kt | util/DesktopActions.kt |
| 剪贴板分享链接弹窗 | features/desktop/clipboard/ClipboardLinkPopup.kt + ClipboardShareRecognition.kt（新增接缝） | ui/clipboard/ClipboardLinkPopup.kt |
| 便携版/安装版 | packaging/windows/*.ps1、installer/、launcher/、构建提案 | 根目录同名脚本 + desktop/build.gradle.kts |

### 2.3 桌面登录与浏览器（任务卡 3）
| 功能 | 交付文件 | 来源 |
|---|---|---|
| JCEF 132 基建/崩溃自愈/原生库安装 | features/desktop/login/JcefHolder.kt、JcefNativesInstaller.kt | ui/jcef/同名 |
| 登录面板（Cookie 轮询/稳定采样/手动粘贴兜底） | features/desktop/login/JcefLoginPane.kt | ui/jcef/JcefLoginPane.kt |
| **JcefLoginService（供 AI-1 调用）** | features/desktop/login/JcefLoginService.kt（新增门面） | — |
| Cookie 清除 | features/desktop/login/CookieCleaner.kt | util/CookieCleaner.kt |
| 本机浏览器 Cookie 一键导入（Chrome/Edge/Firefox/360 极速/360 安全/QQ，DPAPI 解密；v20 应用绑定加密跳过） | features/desktop/login/BrowserCookieImporter.kt | util/BrowserCookieImporter.kt |
| 百度分步 Cookie 稳定性策略 | features/desktop/login/BaiduLoginCookiePolicy.kt、BaiduCookieRules.kt（新增可注入规则）、BaiduBrowserCookies.kt、CookieMerge.kt（拆出纯函数） | ui/login/BaiduLoginCookiePolicy.kt、util/BaiduBrowserCookies.kt、data/network/BaiduConstants.kt（Cookie 规则部分）、ui/jcef/JcefLoginPane.kt |

### 2.4 桌面预览/引擎（任务卡 4）
| 功能 | 交付文件 | 来源 |
|---|---|---|
| ffplay 边下边播（嵌入/seek/无引擎提示） | features/desktop/preview/FfplayManager.kt、FfplayPlayer.kt、FfplayWindowFx.kt | data/preview/FfplayManager.kt、ui/components/FfplayPlayer.kt、data/preview/FfplayWindowFx.kt |
| JavaFX 兜底 + 预览总控 | features/desktop/preview/VideoPreviewOverlay.kt | ui/components/VideoPreviewOverlay.kt |
| FFmpeg 引擎在线下载/更新/卸载（私有目录，不改 PATH，镜像走 GitHubMirror） | FfplayManager.kt（download/uninstall/locate）+ components/EngineInstallPrompt.kt | data/preview/FfplayManager.kt、ui/EngineInstallPrompt.kt |
| AcFun HLS TS→fMP4 边下边播 | features/desktop/preview/HlsFmp4Streamer.kt、Fmp4Builder.kt、TsSegmentParser.kt、HlsPreviewSession.kt、PlaylistFetcher.kt（新增，播放列表取回/解析独立实现） | data/preview/同名 + data/download/HlsDownloader.kt（播放列表部分） |
| B 站预览单文件兜底 | features/desktop/preview/Mp4PreviewSession.kt（previewUrl 路径） | data/preview/Mp4PreviewSession.kt |
| **PreviewService（供 AI-1/AI-3 调用）** | features/desktop/preview/PreviewService.kt + PreviewMedia.kt（新增中性模型） | — |
| 跨域凭证头策略 | features/desktop/preview/HlsRequestPolicy.kt | data/download/HlsRequestPolicy.kt（原样语义） |

### 2.5 Windows 通知/保活（任务卡 5）
platform/notify/WindowsToastNotifier.kt（聚合/原地刷新/送达自检+AUMID 兜底/完成通知）、WindowsKeepAwake.kt ← util/同名。

### 2.6 浏览器插件 + 本机桥（任务卡 6）
- browser-extension/ 原样保留（MV3：嗅探/接管/归还+5 分钟冷却/视频卡片/右键/开关）。
- features/desktop/bridge/BrowserBridge.kt、BrowserBridgeServer.kt ← data/bridge/同名。
- 协议核对一致：127.0.0.1:37021-37030 扫描 /ping 取随机 token，/hook 带 X-YunX-Token；CORS 只放行扩展来源。
- 接管弹窗 components/BrowserHookDialog.kt ← ui/components/BrowserHookDialog.kt（线程数改读 SettingsBridge.downloadThreads，上限 512）。

### 2.7 GitHub 全链路（任务卡 7）
| 功能 | 交付文件 | 来源 |
|---|---|---|
| 仓库/账号/文件/Release/raw 解析 | core/github/GitHubLinkParser.kt、GitHubModels.kt | data/network/同名 |
| API（树/README/Release/限额） | core/github/GitHubApi.kt、GitHubResponseCache.kt、GitHubCommitDateCache.kt | data/network/同名 |
| Device Flow（可配置 CLIENT_ID）+ PAT | core/github/GitHubDeviceAuth.kt + features/github/GitHubSignInDialog.kt | data/network/GitHubDeviceAuth.kt、ui/login/GitHubSignInDialog.kt |
| 私有仓库只读（仅 api.github.com GET/HEAD 带凭证） | core/github/GitHubDownloadAuth.kt | data/network/GitHubDownloadAuth.kt |
| Token 加密存储 | core/github/GitHubTokenStore.kt（存储/加密可注入）+ platform/crypto/DpapiTokenCipher.kt（默认 DPAPI） | data/network/GitHubTokenStore.kt + data/security/CredentialCipher.kt（接口形状） |
| 镜像自动测速（5 镜像）/固定/自定义/回退直连 | core/github/GitHubMirror.kt（新增 mirrorUrl） | data/network/GitHubMirror.kt + data/update/UpdateChecker.kt（mirrorUrl 一行） |
| README GFM 图片镜像转换 | features/github/GitHubMarkdownImageTransformer.kt | ui/components/GitHubMarkdownImageTransformer.kt |
| **运行时接缝（新增）** | core/github/GitHubRuntime.kt：HTTP/日志/镜像设置/Token 存储与加密全部可注入 | — |

仓库浏览 UI 在解析页（ResolveViewModel/MainScreen，AI-1/MainAgent 域），消费 core/github 接口即可，本包不越界。

### 2.8 桌面平台适配器（任务卡 8）
| 功能 | 交付文件 | 来源 |
|---|---|---|
| **Gopeed exe 子进程宿主（供 AI-4 调用）** | platform/proc/GopeedProcessHost.kt：start/stop/restart、随机空闲端口、仅 127.0.0.1 监听、就绪探测（NO_PROXY）、pid 残留清理、退出钩子、日志重定向 | data/gopeed/GopeedEngine.kt（进程生命周期部分拆分） |
| Windows 系统/手动代理 | platform/net/SystemProxy.kt + HttpClients.kt + DesktopPlatformBindings.applyNetworkSettings() | data/network/SystemProxy.kt、HttpClients.kt |
| 文件路径/锁适配 | platform/fs/DesktopActions.kt、platform/shell/SingleInstance.kt | util/同名 |
| 安装版 + 便携版产出 | packaging/windows/ + installer/ + launcher/ + picker/ + 构建提案 | 根目录脚本 + desktop/build.gradle.kts |

Gopeed 边界：**内核字节（官方下载+sha256/本地导入/更新/卸载）与 REST 客户端归 AI-4**（core/gopeed）；
AI-4 导入/卸载前先调 `GopeedProcessHost.stop()`，完成后 `syncInstalledState()`，REST 连 `GopeedProcessHost.port`。

## 3. 接缝与合并指引（MainAgent 必读）

### 3.1 core/github 的 Android 复用
补充口径把 AI-2 的 core 独占目录限定为 `core/**/github/**`，故 GitHub 实现放
`core/src/jvmAndAndroidMain`（Android 与桌面共用 JVM 实现，OkHttp/org.json 均为口径锁定库）。
模块不依赖任何平台目录：HTTP/日志/镜像设置/Token 存储/加密经 `GitHubRuntime` 注入。
- 桌面：`DesktopPlatformBindings.bindAll(...)` 已绑好。
- Android：由主 AI（AI-1）在启动时绑定同形实现（SharedPreferences 存储 + AI-1/AI-5 加密器 + AI-5 日志）。
  **AI-2 不写任何 Android 代码。**

### 3.2 启动绑定顺序（桌面）
1. AI-5 StorageMigrator 完成旧三端迁移（含旧注册表 prefs → 本地文件，两次启动校验）；
2. `DesktopPlatformBindings.bindAll(diagnosticLog, settingsBackend, tokenCipher, networkInterceptor)`；
3. `PlatformContext.init()`；
4. `DesktopPlatformBindings.applyNetworkSettings()`；
5. JcefLoginService.warmUp()、GitHubMirror.ensureFresh()、BrowserBridgeServer.start()、托盘/通知装配。

### 3.3 需要 MainAgent 绑定的接缝（一览）
| 接缝 | 默认行为（未绑定） | 合并时绑定 |
|---|---|---|
| PlatformLog.bind | stdout 兜底 | AI-5 DiagnosticLog |
| SettingsBridge.bind | java.util.prefs（yunx/settings 节点） | AI-5 SettingsStore get/set 适配（键名已按契约） |
| HttpClients.diagnosticInterceptor | 不记网络诊断 | AI-5 DiagnosticNetworkInterceptor |
| GitHubRuntime.tokenCipher | 桌面默认 DpapiTokenCipher | **兼容旧 YunX-Desktop Token 请改绑 AI-5 FileCredentialCipher 适配**（旧密文 yunx:v1: 前缀） |
| BaiduCookieRules.impl | 内置同语义实现 | 可绑 AI-1 BaiduConstants 适配（消除重复） |
| ClipboardShareRecognition.recognizer | 内置保守 URL 识别（域名规则对齐上游） | 绑 AI-1 ShareLinkParser 适配（完整解析） |
| PlaylistFetcher | 预览侧独立实现（与 AI-4 HLS 同语义） | 如 AI-4 暴露同形接口可改绑消除重复 |
| DesktopMotion/DesktopMotionPolicy | 原速/不减少动效 | 绑 AI-5 主题设置（reduceMotion） |
| launcher PreferencesFactory | 默认 com.yunx.core.storage.FilePreferencesFactory，可用环境变量 YUNX_PREFS_FACTORY 覆盖 | AI-5 确认实际包名（见 CONTRACT_CHANGES.md 假设登记） |

### 3.4 构建合并
- `packaging/windows/windowsApp.build.gradle.kts` 是 **windowsApp 构建脚本提案**（模块级构建文件由 MainAgent 定稿）：
  已含 AI-2 全部依赖（Compose Desktop 1.7.3 / JCEF 132.3.1 / JavaFX 17.0.13:win / JNA 5.14.0 / mp4parser / markdown-renderer 0.33.0 等）、
  compileDarkMode / exportRuntimeLibs / exportJcefNatives / picker 资源打包 / jpackage 配置。
- Main.kt（mainClass=com.yunx.desktop.MainKt）由 MainAgent 合并提供；version.txt 由 MainAgent 维护。
- 产物沿用 **YunX-Desktop** 命名（exe/cfg/AUMID YunX.Desktop/数据目录 .yunx-desktop）：
  保证 Toast 快捷方式 AUMID、旧版升级与数据迁移兼容；如需品牌改名由 MainAgent 统一决策（涉及 launcher/iss/ps1/AUMID 联动）。

## 4. 未完成项 / 风险（诚实清单）

1. **Compose/JCEF/JavaFX UI 文件未在本环境编译**（无这些依赖的完整 Gradle 环境）：
   FfplayPlayer、VideoPreviewOverlay、JcefLoginPane、JcefHolder、JcefNativesInstaller、JcefLoginService、
   GitHubSignInDialog、GitHubMarkdownImageTransformer、ClipboardLinkPopup、BrowserHookDialog、
   FadeAlertDialog、EngineInstallPrompt、SnackbarController、BackHandler、CookieCleaner。
   已做：包名/导入全量重写 + 静态导入审计（无悬空 com.yunx 引用）+ 纯逻辑部分编译验证。
   **需在 MainAgent 统一构建（:windowsApp:run / 打包）时最终验证。**
2. Windows 专属行为（DPAPI、Toast、IFileDialog、注册表代理、darkmode.dll、JCEF）只能在 Windows 真机冒烟；
   本环境（Linux）验证的是纯逻辑与协议层。
3. 旧 Token 兼容：默认 DPAPI 加密器读不了旧版 yunx:v1: 密文 —— 合并时务必按 §3.3 改绑 FileCredentialCipher，
   否则老用户 GitHub Token 表现为「未配置」（不会丢数据，密文仍在）。
4. 主窗口壳装配项（关闭行为/启动位置/常驻滚动条/剪贴板弹窗挂载/接管回调注册）在 MainAgent 合并域，
   平台原语与接口已就位（§2.1、§2.6）。
5. PlaylistFetcher/BaiduCookieRules/ClipboardShareRecognition 的内置兜底实现与 AI-1/AI-4 存在少量语义重复，
   均为「可注入 + 默认兜底」设计，合并后可一行改绑消除（§3.3）。
6. 图标裁剪 jar 沿用参考版（92 图标口径）；合并后若新增图标引用需按 BUILD.md 重新裁剪。

---

## 5. 合并收口（MainAgent 执行，2026-12-31）

在统一工程 `YunX-Unified`（基线：`v2` 骨架 + AI-1）上合入 AI-2 交付包，并完成 AI-2 交付说明中留给 MainAgent 的接缝与收口项：

| 收口项 | 文件 | 说明 |
|---|---|---|
| 公共契约补齐 | `core/src/commonMain/.../api/Diagnostics.kt` | 按冻结契约 v0.1 落地 `DiagModule` + `DiagnosticLog`（AI-5 未合入时 AI-2 日志门面的编译依赖，签名未变） |
| Windows 模块构建脚本定稿 | `windowsApp/build.gradle.kts` | 以 `packaging/windows/windowsApp.build.gradle.kts` 提案为底，含全部依赖、`compileDarkMode`、`exportRuntimeLibs/exportJcefNatives`、`generateAppVersion`、picker 资源、jpackage 配置 |
| 版本号单一来源 | `version.txt` | `2.0.0` / `Beta=0` |
| core 测试依赖 | `core/build.gradle.kts`、`gradle/libs.versions.toml` | jvmTest 增加 `kotlinx-coroutines-test:1.9.0`、`mockwebserver:4.12.0` |
| 可见性修复 | `core/.../github/GitHubDeviceAuth.kt` | `client` 由 `internal` 改为 `public`，供同仓库 `windowsApp` 的 `GitHubSignInDialog` 做 PAT 校验 |
| **主窗口壳装配（核心收口）** | `windowsApp/src/main/kotlin/com/yunx/desktop/Main.kt` | 启动顺序按 §3.2：偏好工厂兜底 → 单实例 → 渲染后端（环境变量 > `renderBackend` 设置 > 老旧显卡检测）→ `DesktopPlatformBindings.bindAll()` → `PlatformContext.init()` → `applyNetworkSettings()` → 暗色菜单桥 → 桥接服务 → JCEF 后台预热 + GitHub 镜像测速；托盘（左键恢复 / 右键 Win32 原生菜单 + 暗色刷新）；关闭行为 `closeBehavior`（ask 弹 `FadeAlertDialog` / tray 最小化 / exit 淡出退出）；启动位置 `windowPosition`（last/custom 还原 AWT 像素坐标、四角/居中、遮罩 `PositionPicker`）；淡入 `WindowFx`；剪贴板监听 + 弹窗 + 「打开」请求消费；`BrowserHookDialogWindow`；`GlobalSnackbarHost` + `OverlayDialogHost`；暗色标题栏 `WindowsTitleBar`；异常兜底写 `PlatformLog` |
| 桌面能力面板 | `Main.kt` 内 `DesktopHome` | GitHub 登录/退出/镜像测速、预览引擎状态与 FFmpeg 引擎下载/卸载、浏览器插件桥状态、关闭行为/启动位置/剪贴板开关 —— 所有 AI-2 能力在桌面端可直接操作验证 |
| CI | `.github/workflows/ci.yml` | Linux：`:core:jvmTest` + `:windowsApp:test`；Windows：`:windowsApp:test :windowsApp:jar :windowsApp:compileDarkMode :windowsApp:exportRuntimeLibs`；Android：`:androidApp:assembleDebug` |
| 取消项说明 | — | §3.3 中需 AI-1/AI-4/AI-5 适配的接缝（SettingsStore、DiagnosticLog、FileCredentialCipher、BaiduConstants、ShareLinkParser、reduceMotion、launcher 偏好工厂）已在 Main.kt / DesktopPlatformBindings 预留调用点：AI-5 合入后分别经 `DesktopPlatformBindings.bindAll(...)`、`SettingsBridge.bind`、`DesktopMotionPolicy`、`installPreferencesFactoryFallback()` 一行接入 |

合并后新增修正：
- `GitHubSignInDialog` 的 PAT 校验改用 `GitHubDeviceAuth.client`（已公开）；
- `Main.kt` 按 Compose 1.7 实验 API 标注 `@file:OptIn(ExperimentalComposeUiApi::class)`；
- `PositionPicker.pick(scale=...)` 将 AWT `scaleX`（Double）显式转 `Float`。
