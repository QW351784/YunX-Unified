# AI-2 公共接口变更 / 接缝假设登记

## 1. 冻结契约变更

**无。** 未修改 `core/api` 任何签名（DirectDownloadLink / CloudProvider / DownloadRequest / Settings 键名 / DiagnosticLog 均按 v0.1 使用）。

## 2. 新增依赖登记（按补充口径要求）

均为参考工程既有依赖，版本按口径/参考锁定，无新增 Gradle 插件：

| 依赖 | 版本 | 用途 |
|---|---|---|
| me.friwi:jcefmaven + jcef-natives-windows-amd64 | 132.3.1（JCEF 132） | 内嵌 Chromium 登录 |
| org.openjfx:javafx-{base,graphics,media,swing} | 17.0.13:win | JavaFX 预览兜底 |
| net.java.dev.jna:jna / jna-platform | 5.14.0 | Win32/DPAPI/注册表 |
| com.mikepenz:multiplatform-markdown-renderer-m3 | 0.33.0（必须 0.33.x，0.34 与 Compose 1.7.3 二进制不兼容） | GitHub README GFM |
| org.mp4parser:muxer | 1.9.56 | DASH/MP4 重封装（AI-4 共用） |
| org.apache.commons:commons-compress | 1.27.1 | CEF 原生库 tar.gz 重打 |
| org.jetbrains.androidx.lifecycle:lifecycle-*-compose | 2.8.4 | Compose Desktop viewModel |
| com.squareup.okhttp3:mockwebserver（test） | 4.12.0 | GitHub Device Flow 单测 |

## 3. 接缝假设（需 MainAgent 合并时确认，非契约变更）

| # | 假设 | 影响项 | 建议处理 |
|---|---|---|---|
| A1 | SettingsStore 适配形状：`SettingsBridge.KeyValueBackend { getString(key): String?; putString(key, value) }`，键名用契约 camelCase | AI-5 | 合并时把 SettingsStore.get/set 一行适配绑入 `SettingsBridge.bind`；若 AI-5 接口带类型化 get/set，适配层做字符串化即可 |
| A2 | launcher 的 PreferencesFactory 默认类名 `com.yunx.core.storage.FilePreferencesFactory`（可用环境变量 YUNX_PREFS_FACTORY 覆盖） | AI-5 | AI-5 定稿实际包名后，改 launcher 默认值或经环境变量注入 |
| A3 | 旧版 GitHub Token 密文为 `yunx:v1:` 前缀（FileCredentialCipher 格式）；本包默认 DPAPI（`yunx:dpapi:v1:`） | AI-5 / AI-1 | 合并时经 `DesktopPlatformBindings.bindAll(tokenCipher=...)` 改绑 FileCredentialCipher 适配，保证旧 Token 可读 |
| A4 | Gopeed 分工：AI-4 拥有内核字节与 REST；AI-2 拥有进程生命周期。AI-4 导入/卸载前调 `GopeedProcessHost.stop()`，之后 `syncInstalledState()`，REST 连 `GopeedProcessHost.port`（127.0.0.1） | AI-4 | 按此接口对接；如需宿主暴露更多（如自定义启动参数），在 CONTRACT_CHANGES 追加 |
| A5 | 预览接口：AI-1/AI-3 经 `PreviewService.fromDirectLink/media(...)` 构造 `PreviewMedia`，UI 入口 `VideoPreviewOverlay(media, onDismiss)`；AI-1 的 VideoMedia→PreviewMedia 字段一一对应 | AI-1 / AI-3 | 结果页/网盘页一行映射接入 |
| A6 | 登录接口：AI-1 经 `JcefLoginService.LoginContainer(...)` 嵌入登录容器，`warmUp/isAvailable/clearCookies/discoverBrowsers/importCookies` 为冻结门面 | AI-1 | 登录页按此接入；平台登录 URL/必需 Cookie 键由 AI-1 提供 |
| A7 | Android 复用 core/github：经 `GitHubRuntime` 绑定（HTTP/日志/镜像设置/Token 存储/加密），AI-2 不写 Android 代码 | AI-1（MainAgent） | Android 启动时绑定同形实现 |
| A8 | 产物命名沿用 YunX-Desktop（exe/cfg/AUMID/数据目录），保证旧版升级与 Toast AUMID 兼容 | MainAgent | 如品牌改名需联动 launcher/iss/ps1/AUMID/迁移逻辑，统一决策 |

## 4. 给其他 AI 的接口速查（AI-2 暴露）

```kotlin
// JCEF 登录（AI-1）
JcefLoginService.warmUp(); JcefLoginService.isAvailable()
JcefLoginService.LoginContainer(loginUrl, domains, requiredKeys, platform, onSave, onBack, onSaved, onSwitchToPaste, anyOfKeys)
JcefLoginService.clearCookies(domains); JcefLoginService.discoverBrowsers(); JcefLoginService.importCookies(browser, domains)

// 预览（AI-1 / AI-3）
PreviewService.fromDirectLink(link: DirectDownloadLink): PreviewMedia
PreviewService.media(url, kind, fileName, size, isHls, headers, quality, audioUrl, audioHeaders, motionUrl, previewUrl)
VideoPreviewOverlay(media: PreviewMedia?, onDismiss)
PreviewService.engineKind() / downloadEngine(onProgress) / uninstallEngine()

// Gopeed 进程宿主（AI-4）
GopeedProcessHost.start(downloadDir): Int  // 返回 127.0.0.1 端口
GopeedProcessHost.stop(); GopeedProcessHost.restart(downloadDir)
GopeedProcessHost.state / port / lastError / exeFile() / syncInstalledState()

// 系统代理 / 网络（全体）
DesktopPlatformBindings.applyNetworkSettings()   // proxyMode/proxyHost/proxyPort/http2Enabled
HttpClients.apiClient() / downloadClient() / setProxy / setHttp2Enabled

// GitHub（全体，core/github）
GitHubLinkParser.parse(text); GitHubApi(...); GitHubMirror.activePrefix() / mirrorUrl(url) / refresh()
GitHubTokenStore.getToken() / setToken() / hasToken()
```

## 5. 合并收口记录（MainAgent，2026-12-31）

- `core/api/Diagnostics.kt` 由 MainAgent 按冻结契约 v0.1 补全（AI-5 未合入期间的编译依赖），签名未变。
- `:core` jvmTest 增加 `kotlinx-coroutines-test:1.9.0` 与 `okhttp mockwebserver:4.12.0` 测试依赖（AI-2 单测需要，版本与口径一致）。
- `GitHubDeviceAuth.client` 由 `internal` 改为 `public`（供同仓库 `windowsApp` 的 `GitHubSignInDialog` 做 PAT 校验，属 `core/github` AI-2 目录内可见性调整）。
- `windowsApp/build.gradle.kts` 按 `packaging/windows/windowsApp.build.gradle.kts` 提案定稿；根 `version.txt` 建立（2.0.0 / Beta=0）。
