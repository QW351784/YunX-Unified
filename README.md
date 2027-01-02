# YunX-Unified

云析三端（Android 原版 / Flutter 版 / Windows 桌面版）融合后的统一工程骨架。许可证：**AGPL-3.0-or-later**，保留上游版权头。

## 目录结构

```text
YunX-Unified/
├─ core/                    Kotlin Multiplatform 共享核心
│  └─ src/
│     ├─ commonMain/kotlin/com/yunx/core/api/       冻结契约（只读，扩展写 CONTRACT_CHANGES.md）
│     ├─ jvmAndAndroidMain/kotlin/com/yunx/core/    两端共用实现（含 AI-1 legacy 核心）
│     ├─ androidMain/                               Android actual（由对应 owner 增加）
│     ├─ jvmMain/                                   Windows/JVM actual
│     └─ jvmTest/kotlin/                            共享核心 JVM 单测
├─ androidApp/              Android Jetpack Compose 壳（当前为占位 MainActivity）
├─ windowsApp/              Compose Desktop 壳（当前为占位 Main.kt）
├─ browser-extension/       Windows 附属 MV3 扩展占位（仅 AI-2）
├─ packaging/windows/       Windows 安装版/便携版打包（仅 AI-2）
├─ docs/                    分工、差异清单、接口契约
└─ CONTRACT_CHANGES.md      公共契约变更登记
```

## 工具链（锁死，不要自行升级）

- Kotlin **2.1.0**、Gradle **9.0.0**（wrapper 自带）、JDK **17**
- Android：AGP **8.13.0**，compileSdk 36 / minSdk 24 / targetSdk 34，Compose BOM 2026.06.01，Material3 Expressive 1.5.0-alpha18，Room 2.6.1，Media3 1.4.1，Coil 3.0.4，webkit 1.17.1
- Windows：Compose Desktop **1.7.3**、JCEF 132、ffplay/FFmpeg
- 共享依赖：OkHttp 4.12.0、kotlinx-coroutines 1.9.0、org.json（JVM）

## 构建命令

```bash
# 共享核心 JVM 测试（需要 JDK 17 + Android SDK 36 才能解析 androidTarget）
./gradlew :core:jvmTest

# Android 调试包
./gradlew :androidApp:assembleDebug

# Windows 桌面端运行
./gradlew :windowsApp:run
```

国内网络默认走阿里云镜像；CI 可设 `YUNX_USE_MIRROR=false` 走官方源。

## 当前状态（截至 2027-01-02，v6 五路全量合并：AI-1 + AI-2 + AI-3 + AI-4 + AI-5）

- **已合入全部五路**：
  - AI-1：解析/账号/历史/收藏/.yunx 备份/命名嗅探；
  - AI-2：Windows 主壳/JCEF/GitHub/浏览器扩展/打包/安装器/位置选择器；
  - AI-3：云盘/上传/预览（core + Android + Windows + Manifest/权限/图标/FileProvider）；
  - AI-4：下载与合轨（core 内置 Range/HLS/Gopeed/P2P/Baidu P2P/DASH/Live Photo/下载管理 + Windows 下载中心 + Android 下载页/前台保活服务 + 37 个单测）；
  - AI-5：设置/主题/多语言/诊断/公告/存储迁移/引导（core + Android + Windows + 45 个语言资源）。
- **入口接线**：
  - Android `MainActivity` -> `YunXRootScreen`：顶层页签「解析（含账号/历史/收藏）/网盘/上传/下载/设置」，`YunXAndroidServices` 装配 `YunXServices`；Manifest 已并入 AI-4 的 `YunXDownloadKeepAliveService` 前台服务声明；
  - Windows `Main.kt`：顶层页签「解析与账号/网盘与上传/下载中心/设置/桌面能力」，`DesktopYunXServices` 装配 `YunXServices` 并绑定 `DesktopPlatformBindings`；设置页 `ENGINES/EXPERIMENTAL/DEBUG/THREADS` 外部路由指向下载中心。
- **合并中修复**：
  - 合并 AI-4 后修复 `ChunkDownloader.downloadSingleStream` 完成分支误用 `return@use` 导致单流下载完成后死循环的问题（改为 `return@withContext`）；
  - `core` 的 `jvmAndAndroidMain` 将 OkHttp 与 kotlinx-coroutines 改为 `api` 依赖，避免 Android 运行时缺 OkHttp 类；
  - `probe()` 在 HEAD 已给出大小时不再发 `Range: bytes=0-0` 探测，避免服务端忽略 Range 时探测阶段下载整文件；
  - 补齐冻结契约 `CloudProvider.kt`、`DownloadRequest.kt`，合并 AI-4 `DownloadRequest/DashTracks/VideoNamingContext` 最终版；
  - AI-5 的 45 个资源并入 Android `res/values*/`，并处理法语撇号等 aapt 转义。
- **真实 Gradle 验证（2027-01-02，Linux 云主机 JDK 17 / Gradle 9.0.0 / Android SDK 36）**：
  - `./gradlew :core:jvmTest` → **187 tests / 0 fail / 0 err**（31 个测试类：AI-1 27 + AI-2 17 + AI-3 57 + AI-4 37 + AI-5 49）；
  - `./gradlew :windowsApp:test` → **20 tests / 0 fail / 0 err**（5 个测试类）；
  - `./gradlew :windowsApp:compileKotlin` → BUILD SUCCESSFUL；
  - `./gradlew :androidApp:assembleDebug` → BUILD SUCCESSFUL，APK 约 15 MB，`sha256=66eb48c4956ba990239221df0cb77373da627fec251af45ca1c41726934ad3a8`（`output/AI-1/artifacts/androidApp-debug.apk`）。
- **已知边界（未完成项）**：
  - AI-3 的 `CloudProviderRegistry` 仍为空注册表（10 个网盘平台 Provider 实现未交付/未接入），网盘/上传页面可打开但实际操作会提示「Provider 尚未接入」；
  - AI-5 的 `AuthBackupPort` / `LegacyAccountSink` / `LegacyCrypto` 与公告已读 DAO 尚未对接 AI-1 账号/历史存储（当前用默认空实现/内存 DAO）；
  - Android 端未引入 Gopeed AAR，磁力/ed2k 需后续接入；百度 P2P 真实 peer 数据面通过 `BaiduSliceSource` 端口注入，默认自动回退 CDN；
  - 本环境仅验证 Linux 编译与单测，Windows 安装包/便携包、JCEF 登录、真实平台联网解析与端到端下载未在 Windows/Android 真机回归；
  - 本合并版保存在本地工程与交付包中，尚未推送覆盖 GitHub `QW351784/YunX-Unified` 的 `main`（远端目前为 AI-2 + AI-4 历史提交）。
- 构建参数：`compileSdk = 36`、`buildToolsVersion = "36.0.0"`、`gradle.properties` 保持低内存配置（`-Xmx1200m`、parallel、caching、in-process）；本机环境使用 `GRADLE_USER_HOME=/home/user/.local/yunx_gradle`、JDK 17 位于 `/home/user/.local/yunx_tools/jdk-17.0.21.1+2`、Android SDK 位于 `/home/user/.local/yunx_tools/android-sdk`。

## 分工与目录归属（必须遵守）

以 `docs/YunX-Unified分工说明.md` 为唯一口径：
- 仅 Android 手机端 + Windows 桌面端（含 Windows 附属 browser-extension），Flutter 只作参考；
- 每项只改自己独占目录；**`AndroidManifest.xml` 与 Android 平台宿主只归 AI-3**，**`windowsApp/platform/**`、JCEF、打包、GitHub、插件只归 AI-2**；
- 跨目录需要接口/Manifest 条目时，在自己的 `CHANGES.md` 交付片段，由对应 owner 合并，禁止直接修改。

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

## v8 增量（2027-01-02：电脑端收口到 100%）
- **桌面云盘/上传可用化**：`CloudDriveScreen` 支持 10 平台切换/路径导航/排序/多选/缩略图/动作栏；`CloudFileSheets` 全部改为真实表单（新建、重命名、移动目录选择、删除确认、创建分享按 `SharePolicy` 校验、直链/分享结果复制打开）；`UploadScreen` 增加平台切换与按平台根目录上传；`Main.kt` 网盘页拆为「个人网盘 / 上传」子页签并在上传完成后刷新。
- **旧 Windows 数据迁移**：`WindowsLegacyMigration` 导入旧 `yunx.db` 账号表；新增 `LegacyFileCredentialCipher`（AES-GCM `yunx:v1:`，支持 loose / 机器指纹 PBKDF2 包裹 / DPAPI 包裹旧 `credential.key`，只读不生成新密钥）、`DesktopLegacyAccountSink`（写入统一 `AccountStore`，失效密文标 `needsRelogin`）、`StorageAnnouncementReadDao`（公告已读持久化）；启动时执行 `DesktopLegacyStartup.run`。
- **5 语言本地化**：新增 `strings_desktop.xml`（5 语言 × 215 key）与 `DesktopStrings`，覆盖主窗口、云盘/上传、解析/账号/历史/收藏、下载中心；`StringResourceFiles.SETTINGS_FILES` 纳入该文件。
- **测试与验证**：`:core:jvmTest` 196/196、`:windowsApp:test` 22/22 通过，`:windowsApp:compileKotlin` 与 `:androidApp:compileDebugKotlin` 通过；新增 `LegacyWindowsMigrationTest`（4 项）与 `DesktopPersistentPortsTest`（2 项）。
