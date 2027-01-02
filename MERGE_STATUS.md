# YunX-Unified 五路合并状态（2027-01-02，v6）

## 五路合并结果
| 路 | 范围 | 状态 |
|---|---|---|
| AI-1 | 解析/账号/历史/收藏/.yunx 备份/命名嗅探（MainAgent 承担） | 已合入并接线 |
| AI-2 | Windows 桌面主壳、JCEF、GitHub、浏览器扩展、打包/launcher/picker/installer | 已合入并接线 |
| AI-3 | 云盘/上传/预览（core + Android + Windows + Manifest/权限/图标/FileProvider） | 已合入并接线；10 平台 Provider 实现仍未接入 |
| AI-4 | 下载/合轨（Range/HLS/Gopeed/P2P/Baidu P2P/DASH/Live Photo/下载管理 + 两端下载页 + 37 单测） | 已合入并接线 |
| AI-5 | 设置/主题/多语言/诊断/公告/存储迁移/引导（core + Android + Windows + 45 语言资源） | 已合入并接线；部分 AI-1 端口待接 |

## 本轮合并 AI-4 修改/修复
- 合入 AI-4 提交 `41cba52`（含 `77dc4d3`）的全部新增源码：`core/download|gopeed|p2p|mux`、37 个单测、Win 下载中心、Android 下载页与前台保活服务；`core/api/DownloadRequest.kt` 采用 AI-4 最终契约版。
- 修复 `ChunkDownloader.downloadSingleStream` 完成分支误用 `return@use` 导致单流下载完成后死循环（改为 `return@withContext`）；这是 AI-4 CI 中测试卡住的根因。
- 优化 `probe()`：HEAD 已返回大小时不再发 `Range: bytes=0-0` 探测，避免忽略 Range 的服务端在探测时返回整文件。
- `core` 的 `jvmAndAndroidMain` 改为 `api(libs.okhttp)`、`api(libs.kotlinx.coroutines.core)`，Android 运行时补齐 OkHttp 依赖。
- Android Manifest 并入 AI-4 `YunXDownloadKeepAliveService` 前台服务声明（替代 AI-3 原占位 `DownloadService`）；`YunXRootScreen` 增加「下载」页签；Windows `Main.kt` 增加「下载中心」页签并接通 AI-5 设置路由。
- 写入 `output/AI-4/{CHANGES.md,TEST_REPORT.md,android_manifest_entries.xml}`，合并 CONTRACT_CHANGES。

## 验证结果（Linux 云主机，JDK 17 / Gradle 9.0.0 / Android SDK 36）
- `:core:jvmTest`：**187/187 通过**（31 类，AI-1 27 + AI-2 17 + AI-3 57 + AI-4 37 + AI-5 49）
- `:windowsApp:test`：**20/20 通过**（5 类）
- `:windowsApp:compileKotlin`：BUILD SUCCESSFUL
- `:androidApp:assembleDebug`：BUILD SUCCESSFUL；APK `output/AI-1/artifacts/androidApp-debug.apk`（15 MB，sha256 `66eb48c4956ba990239221df0cb77373da627fec251af45ca1c41726934ad3a8`）

## 已知未完成项（如实）
1. `CloudProviderRegistry` 仍为空（10 平台 Provider 实现未交付），云盘/上传 UI 可打开但不能实际列目录/上传；需补 10 平台协议实现或接入参考源码。
2. `AuthBackupPort` / `LegacyAccountSink` / `LegacyCrypto` / 公告已读 DAO 未对接 AI-1 账号与历史存储（当前默认空/内存实现）。
3. Android 无 Gopeed AAR，磁力/ed2k 需后续接入；百度 P2P 无真实 peer 数据面时走 CDN 回退（设计如此）。
4. Windows 安装包/便携包、JCEF 真机登录、Android 真机下载/MediaMuxer 合轨未在本 Linux 环境实机回归。
5. 本地五路合并版未推送 GitHub 远端（`QW351784/YunX-Unified` main 目前仅含 AI-2 与 AI-4 提交）。

## v7 增量（2027-01-02：个人网盘与认证备份接入）
- **10 平台个人网盘 Provider 已实现并接线**：新增 `core/src/jvmAndAndroidMain/kotlin/com/yunx/core/cloud/LegacyCloudProviders.kt`（`QuarkCloudProvider`、`UcCloudProvider`、`BaiduCloudProvider`、`C139CloudProvider`、`Pan123CloudProvider`、`Pan115CloudProvider`、`GuangYaCloudProvider`、`LanzouCloudProvider`、`ILanzouCloudProvider`、`XunleiCloudProvider`），复用旧版 `legacy/data/network/*Api` 协议实现；`CloudProviderFactory.registry(accountStore)` 在 Windows `Main.kt` 与 Android `YunXRootScreen.kt` 接线，云盘/上传页面可实际操作列目录、取直链、新建/重命名/移动/删除、上传、转存与创建分享。
- **认证备份端口已接线**：新增 `core/src/jvmAndAndroidMain/kotlin/com/yunx/core/auth/AccountAuthBackupPort.kt`（`.yunx` PBKDF2+AES-GCM 导出 / 明文或加密导入）；Windows `DesktopYunXServices` 与 Android `YunXAndroidServices` 均注入 `AccountAuthBackupPort`，设置页认证备份不再提示未接入。
- **上传桥接**：`UploadSource` 新增 `localPath(): String? = null`，`JvmUploadSource` 返回本地绝对路径，旧版上传 API 可零拷贝复用；非文件来源落临时文件桥接。
- **新增测试**：`core/src/jvmTest/kotlin/com/yunx/core/cloud/CloudProviderWiringTest.kt`（5 项：10 平台注册与能力审计、未登录提示、账号归属校验、认证备份导出导入、口令长度校验）。
- **验证（2027-01-02，Linux 云主机 JDK 17 / Gradle 9.0.0 / Android SDK 36）**：
  - `:core:jvmTest` **192/192 通过**（原 187 + 新增 5）
  - `:windowsApp:test` **20/20 通过**，`:windowsApp:compileKotlin` BUILD SUCCESSFUL
  - `:androidApp:compileDebugKotlin` BUILD SUCCESSFUL
- **仍存边界**：蓝奏云优享版旧版 API 无创建分享方法（能力矩阵标支持，调用会提示「该平台未接入创建分享实现」）；蓝奏云旧版不支持移动文件夹、无配额接口；上述 Provider 已通过编译与注册/提示级单测，尚未用真实账号联网回归（需用户提供登录态）；Windows 安装包/便携包待 GitHub Actions windows-package 作业验证。
