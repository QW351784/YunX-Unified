# YunX-Unified 统一工程分工说明（给 5 个 AI）

> 本文件是五路并行的唯一口径。功能范围以 `YunX五路并行任务分工（均分版）` 为准，**平台边界、工具链版本、目录归属一律以本文件为准**。

## 1. 目的

把三个开源的「云析 YunX」版本全部融合成**一个工程 `YunX-Unified`**：

- Android 原版：`references/YunX`（基线 `ae85eb0`，v1.3.1，103,558 行）
- Flutter 版：`references/yunx_flutter`（基线 `91fbee5`，1.0.0-beta+1，75,540 Dart + 1,700 Kotlin 行）
- Windows 桌面版：`references/YunX-Desktop`（基线 `04bdd5c`，v1.3.5，100,363 行）

最终交付物只有两个应用：

1. **Android 手机端**（APK）
2. **Windows 桌面端**（安装版 + 便携版）
3. `browser-extension/` 只作为 Windows 桌面端的附属浏览器插件

融合要求：三端全部功能保留，支持直接粘贴/下载网盘直链，Android 与 Windows 的功能清单和管理设置语义一致（系统专属能力按平台适配）。许可证保持 **AGPL-3.0**，保留上游版权头。

**不做什么：**
- 不并入 QWDownloadManager；
- 不产出 iOS / macOS / Linux / Web 应用；
- Flutter 版只作为功能参考和迁移来源，**新工程不编译 Dart/Flutter 代码**。

## 2. 统一工具链与环境（版本锁死）

| 项目 | 统一规定 |
|---|---|
| 工程 | 单工程 `YunX-Unified`：`core`、`androidApp`、`windowsApp`、`browser-extension`、`packaging/windows`、`docs` |
| 生产语言 | **Kotlin 2.1.0**（共享核心 + Android + Windows 全部 Kotlin；不新增 Dart 生产代码） |
| 构建工具 | **Gradle 9.0.0 Wrapper**，**JDK 17** 工具链；不得自行升级版本或更换构建系统 |
| 共享核心 | Kotlin Multiplatform：`core/src/commonMain`（纯契约/模型）+ `core/src/jvmAndAndroidMain`（Android 与桌面共用实现）+ `androidMain` / `jvmMain` 平台 actual |
| 网络/基础库 | OkHttp 4.12.0，kotlinx-coroutines 1.9.0，org.json（Android 内置；JVM 使用 `org.json:json:20240303`） |
| Android | AGP 8.13.0，compileSdk 36，minSdk 24，targetSdk 34；Jetpack Compose BOM 2026.06.01，Material3 Expressive 1.5.0-alpha18，Room 2.6.1，Media3 1.4.1，Coil 3.0.4，androidx.webkit 1.17.1 |
| Windows | Kotlin/JVM 2.1.0 + Compose Desktop 1.7.3，JDK 17，JCEF 132，ffplay/FFmpeg，现有 `packaging/windows` 打包脚本 |
| 浏览器插件 | Chrome/Edge Manifest V3，原生 JS/HTML/CSS；仅 AI-2 维护 |
| 禁止事项 | 不引入 Flutter、Electron、Tauri、Python 运行时；不自行加 Gradle 插件；确需新增依赖必须写进 `CONTRACT_CHANGES.md` 并说明原因 |
| 校验命令 | 核心：`./gradlew :core:jvmTest`；Android：`./gradlew :androidApp:assembleDebug`；Windows：`./gradlew :windowsApp:run` / 对应打包任务；AI 至少完成自己改动范围内的编译或单测 |
| 源码分发 | 所有 AI 使用同一个 `YunX-Unified-并行开发包.zip`，无需逐个登录 GitHub；`references/` 只读参考，不改 |
| 产出格式 | 每人只交 `output/AI-X/`：`files/`（按统一工程相对路径的完整文件或 `patch.diff`）、`CHANGES.md`、`TEST_REPORT.md`、必要时 `CONTRACT_CHANGES.md` |

> 说明：当前状态由主 AI（MainAgent）承担 **AI-1（第 1 份：网盘/视频解析与账号）**；其余四份 AI-2～AI-5 由用户分发给其他 AI。全部成果最终交回主 AI 合并。

## 3. 平台适用范围

| 平台/产物 | 是否适用 | 说明 |
|---|---|---|
| Android 手机端 | ✅ | AI-1/3/4/5 只能改各自功能目录；**Android 平台宿主、Manifest、资源汇总只归 AI-3**（下载前台服务例外归 AI-4） |
| Windows 桌面端 | ✅ | AI-1/3/4/5 只能改各自功能目录；**`windowsApp/platform/**`、JCEF、桌面预览/托盘/打包、GitHub、浏览器插件只归 AI-2** |
| 浏览器扩展（MV3） | ✅（仅 AI-2） | 只服务 Windows 桌面端本机桥，不单独成为第三端 |
| Flutter 版 | ❌ 仅参考 | 功能、交互、文案、能力矩阵可参考；不修改、不编译 |
| iOS / macOS / Linux / Web | ❌ | 不在本轮范围 |

## 4. 五路任务与工作量（各 20%，约 5.5–6 标准人日/项）

| 编号 | 任务 | 独占 `core` 目录 |
|---|---|---|
| AI-1（MainAgent 当前执行） | 网盘/视频解析与账号 | `core/**/parse/**`、`account/**`、`auth/**`、`history/**`、`bookmark/**`、`naming/**` |
| AI-2 | Windows 桌面专属 + GitHub + 浏览器插件 | `core/**/github/**` |
| AI-3 | 个人网盘 + Android 平台宿主能力 | `core/**/cloud/**`、`core/**/upload/**` |
| AI-4 | 下载与合轨增强 | `core/**/download/**`、`p2p/**`、`gopeed/**`、`mux/**` |
| AI-5 | 管理设置与统一配置/迁移/诊断 | `core/**/settings/**`、`storage/**`、`diagnostics/**`、`i18n/**`、`announcement/**`、`support/**` |

### 4.1 目录归属矩阵（必须严格遵守）

| 目录/文件 | 唯一 owner | 其他人 |
|---|---|---|
| `core/src/commonMain/kotlin/com/yunx/core/api/**` | 冻结公共契约（主 AI 维护） | 只读；改接口写 `CONTRACT_CHANGES.md` |
| `core/**/parse, account, auth, history, bookmark, naming` | **AI-1** | 只通过公共接口调用 |
| `core/**/github` | **AI-2** | 只调用 AI-2 暴露的 GitHub 接口 |
| `core/**/cloud, upload` | **AI-3** | 只通过 `CloudProvider`/`DirectDownloadLink` 调用 |
| `core/**/download, p2p, gopeed, mux` | **AI-4** | 只通过 `DirectDownloadLink`/`DownloadRequest` 调用 |
| `core/**/settings, storage, diagnostics, i18n, announcement, support` | **AI-5** | 只通过 `SettingsStore`/`DiagnosticLog` 调用 |
| `androidApp/.../platform/**`、`AndroidManifest.xml`、`res/xml/**`、权限/SAF/MediaStore/深链接/分享/磁贴/悬浮宿主/资源汇总 | **AI-3** | **禁止修改**；需要条目写进自己的 `CHANGES.md`，由 AI-3 合并 |
| `androidApp/.../features/{parse,video,accounts,login,history,bookmarks}/**` | **AI-1** | 只读/调用 |
| `androidApp/.../features/{drive,upload,preview}/**` | **AI-3** | 只读/调用 |
| `androidApp/.../features/download/**`（含 `DownloadService`、下载通知/锁屏继续） | **AI-4** | 只读/调用；Manifest 条目交 AI-3 合并 |
| `androidApp/.../features/{settings,theme,about,support,announcements,onboarding}/**` | **AI-5** | 只读/调用 |
| `windowsApp/.../platform/**`、JCEF/Cookie 导入/ffplay/FFmpeg/托盘/原生对话框/剪贴板/保活/系统代理/窗口/进程宿主 | **AI-2** | **禁止修改**；通过 AI-2 接口调用 |
| `windowsApp/.../features/{parse,video,accounts,login,history,bookmarks}/**` | **AI-1** | 只读/调用；登录页通过 AI-2 的 JCEF 登录容器接口 |
| `windowsApp/.../features/{cloud,upload}/**` | **AI-3** | 只读/调用 |
| `windowsApp/.../features/download/**`（含引擎管理/Tracker/实验性/下载调试页） | **AI-4** | 只读/调用；Gopeed 进程宿主由 AI-2 提供 |
| `windowsApp/.../features/{settings,theme,about,support,announcements,onboarding}/**` | **AI-5** | 只读/调用 |
| `browser-extension/**`、`packaging/windows/**`、`launcher/**`、`picker/**`、`installer/**` | **AI-2** | **禁止修改** |
| `docs/**`、`README` | 各 AI 只改自己的任务说明；主 AI 汇总 | 不覆盖别人的文档 |

### 4.2 防“又干到安卓”的硬规则

1. **AI-2 对 `androidApp/` 是 0 文件改动**。桌面需求里凡是涉及 Android 的，只写“Android 侧由 AI-1/3/4/5 按接口接入”，不写 Android 实现。
2. **AI-4 只能在 `features/download/**` 内改 Android**，不得修改 `androidApp/platform/**`、`AndroidManifest.xml`、解析/云盘/设置页面。
3. **`AndroidManifest.xml`、`androidApp/platform/**`、`res/xml/**` 只有 AI-3 能改**；AI-4 的下载服务声明、AI-1 的 Activity 声明等，以代码片段形式写进 `output/AI-X/android_manifest_entries.xml`，由 AI-3 合并。
4. 任何 AI 需要别的 owner 的 Android/Windows 平台能力时，只能调用对方**已经冻结的接口**；缺接口就在 `CONTRACT_CHANGES.md` 登记“原接口→需求→建议签名→影响项”，不得直接改对方目录。
5. 每个 AI 提交前自查：`git diff --name-only` 里出现的路径必须全部落在本文件第 4.1 节自己的 owner 目录内。

## 5. 公共接口约定

公共契约位于 `core/src/commonMain/kotlin/com/yunx/core/api/`（冻结 v0.1，完整定义见源码包 `docs/公共接口契约与工程结构.md`）：

- `DirectDownloadLink`：AI-1 / AI-3 产出，AI-4 消费；`headers` 含凭证只进下载器，不写日志/历史。
- `CloudProvider` / `CloudCapabilities`：AI-3 实现。
- `DownloadRequest`：AI-4 消费；DASH 音轨、Live Photo 动图、详细命名上下文由解析结果传入。
- `SettingsStore`：AI-5 实现，其他项只通过键名读写。
- `DiagnosticLog`：AI-5 实现；其他项统一调用，不各自建日志系统。
- AI-2 额外向其他项提供 `windowsApp/platform` 接口：JCEF 登录容器、Cookie 读取、预览服务、Gopeed 进程宿主、系统代理、托盘/通知。
- AI-3 额外向其他项提供 Android 平台接口：权限/SAF/MediaStore/深链接/磁贴/悬浮宿主/Manifest 合并。

## 6. 合并与验收

1. 5 个 AI 各自只交 `output/AI-X/`，不互相 merge。
2. 主 AI 合并顺序：**AI-5（设置/诊断骨架）→ AI-1（解析/账号）→ AI-4（下载/合轨）→ AI-3（云盘/Android 宿主/Manifest）→ AI-2（Windows 平台/GitHub/插件/打包）**。
3. 合并后统一跑：共享核心单测、Android `assembleDebug`、Windows 打包、旧三端认证备份 `.yunx` 往返、直链下载、管理设置一致性验收。
4. 验收底线：三端功能不缺失；Android/Windows 两端设置和功能列表一致；直链可下载；AGPL-3.0 版权头保留；敏感凭证不落日志。
