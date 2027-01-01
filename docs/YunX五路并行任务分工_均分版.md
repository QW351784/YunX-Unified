> **注意**：本文件仅用于功能范围与工作量参考。**统一工具链、适用平台、目录 ownership、禁止事项以 `docs/YunX-Unified分工说明.md` 为准**；两者冲突时以新说明为准。

# 云析 YunX 五路并行任务分工（均分版）

- 统一工程：`YunX-Unified`（一个工程：`core` 共享核心 + `androidApp` Android 壳 + `windowsApp` Windows 壳 + `browser-extension`）
- 工作量：**5 项各 20%（约 5.5–6 标准人日/项，允许 ±0.5 人日）**；每项功能条数、代码面、测试面按均分口径折算。
- 原则：三端所有功能全部融合，不删功能；直链下载与网盘解析打通；管理设置/界面设置也作为正式功能移植；最终由主 AI 合并。
- 公共契约（`DirectDownloadLink`、`CloudProvider`、`DownloadRequest`、设置键名、`DiagnosticLog`、目录结构、并行纪律）见 `docs/公共接口契约与工程结构.md`，所有 AI 必须遵守。

---

## AI-1｜网盘/视频解析与账号（20%）

**目标**：完成所有内容源解析、直链获取与账号体系，统一产出 `DirectDownloadLink` 给下载管线。

**必须完成**：
1. 10 个网盘分享解析：夸克、UC、迅雷、百度、139、123、115、光鸭、蓝奏云、蓝奏云优享版；提取码识别、免登录浏览/下载、分享目录、临时转存清理、取直链（含请求头/备用链/文件名/大小/预览地址）。
2. 直接下载网盘地址：支持粘贴网盘直链、http(s) 文件直链、已取出的直链，自动识别文件名/平台，统一生成 `DirectDownloadLink`；不强制走分享页。
3. 8 个视频/内容平台：抖音、快手、微博、小红书、AcFun、哔哩哔哩、Pixiv、微信公众平台（从 Android `WechatMpParser` 移植）；实现 B 站逐 P 全展开、小红书全码流可选、微博多规格最大原图、Live Photo 字段解析；结果页两端展示清晰度/大小/预览。
4. 口令：迅雷口令、星海口令兜底、139 云盘口令。
5. 登录与账号：10 网盘 + 8 视频平台（GitHub 登录归 AI-2）；WebView/JCEF 登录调用、Cookie/Token/密码/短信/JWT；多账号（主账号/备注/排序/退出/凭证失效自愈）；凭证加密接口；认证备份 `.yunx`（PBKDF2+AES-GCM）跨平台兼容旧三端。
6. 解析历史（最多 200 条，搜索/分类/复制/再次解析/删除/清空）+ 链接收藏/分类/主页置顶。
7. 文件命名基础设施：详细命名 `MediaNaming`、`DownloadFileNames` 归一化、`MediaTypeSniffer` 图片魔数纠错（供 AI-4 下载流程调用）。

**独占目录**：`core/**/parse/**`、`core/**/account/**`、`core/**/auth/**`、`core/**/history/**`、`core/**/bookmark/**`、`core/**/naming/**`；`androidApp/.../features/{parse,video,accounts,login,history,bookmarks}/**`；`windowsApp/.../features/{parse,video,accounts,login,history,bookmarks}/**`。
**参考源码**：`references/YunX`（10 网盘 API/Repository、`WechatMpParser`、`BilibiliParser`、`XhsParser`、`WeiboParser`、口令、账号、`AuthBackupManager`、`HistoryScreen`、`MediaNaming`、`DownloadFileNames`、`MediaTypeSniffer`）；`references/yunx_flutter`（历史仓库/备份兼容）；`references/YunX-Desktop`（登录 UI 结构参考）。
**验收**：10 网盘 + 8 视频平台 + 口令 + 直链粘贴解析单测全绿；多账号与 `.yunx` 往返测试通过；日志无明文凭证；两端结果页可用并产出正确 `DirectDownloadLink`。

---

## AI-2｜桌面端能力 + GitHub + 浏览器插件（20%）

**目标**：保留并补齐 Windows 桌面端全部原生能力，同时完成 GitHub 全链路与浏览器插件桥。

**必须完成**：
1. Windows 原生外壳：托盘 + Win32 原生菜单 + 深色菜单桥 `darkmode.dll`、关闭行为、启动位置、淡入淡出、常驻滚动条、渲染后端切换。
2. 文件/系统集成：`IFileDialog` 原生对话框、Known Folder 下载目录、`explorer /select` 定位、剪贴板分享链接弹窗、主窗口位置 picker、便携版/安装版（jlink/jpackage/Inno Setup/launcher）。
3. 桌面登录与浏览器：JCEF 132 登录基建/Cookie 自动读取清除/原生库安装、本机浏览器 Cookie 一键导入（Chrome/Edge/Firefox/360/QQ，DPAPI 解密）、`JcefLoginService` 供 AI-1 调用。
4. 桌面预览/引擎：ffplay 边下边播（嵌入/seek/无引擎提示）、JavaFX 兜底、FFmpeg 引擎在线下载/更新/卸载（私有目录，不改 PATH）、AcFun HLS TS→fMP4 边下边播、B 站预览单文件兜底；提供 `PreviewService` 供 AI-3 网盘预览与 AI-1 视频预览调用。
5. Windows 通知/保活：Toast 聚合、原地刷新、送达自检+AUMID 兜底、完成通知、阻止休眠。
6. 浏览器插件：`browser-extension/` MV3（资源嗅探/接管下载/归还+5分钟冷却/视频卡片/右键/开关）+ 本机回环桥 `127.0.0.1:37021-37030` 随机 token。
7. GitHub 全链路：仓库/账号/文件/Release/raw 解析、仓库树/README GFM/镜像自动测速（5 镜像）/固定/自定义/回退直连、Device Flow（可配置 CLIENT_ID）+PAT、私有仓库只读（仅 api.github.com GET/HEAD 带凭证）、Token 加密存储与登录 UI。
8. 桌面平台适配器：Gopeed exe 子进程宿主、Windows 系统/手动代理 `SystemProxy`、文件路径/锁适配；Windows 安装版 + 便携版产出。

**独占目录**：`windowsApp/**/platform/**`、`windowsApp/**/features/desktop/**`、`windowsApp/**/features/github/**`、`core/**/github/**`、`core/**/jvmMain/**/platform/**`、`browser-extension/**`、`packaging/windows/**`、`launcher/**`、`picker/**`、`installer/**`。
**参考源码**：`references/YunX-Desktop`（`ui/jcef/*`、`util/{TrayManager,WindowsToastNotifier,WindowsKeepAwake,BrowserCookieImporter}.kt`、`data/preview/*`、`ui/components/{FfplayPlayer,VideoPreviewOverlay}.kt`、`data/network/{GitHub*,SystemProxy}.kt`、`data/bridge/*`、`browser-extension/`、`launcher/`、`picker/`、`installer/`、`docs/BUILD.md`）；`references/YunX`（`GitHubApi`/`GitHubLinkParser`/登录页参考）。
**验收**：Windows 安装版+便携版可构建；JCEF 登录、浏览器 Cookie 导入、ffplay/JavaFX/FFmpeg、托盘/Toast/剪贴板、浏览器插件桥、GitHub 公开/私有/镜像/README 全部冒烟通过；不改其他 AI 的业务目录（登录页如需改动通过接口/对应任务交付说明）。

---

## AI-3｜个人网盘与移动端能力（20%）

**目标**：10 平台个人网盘两端全功能 + Android 移动端系统能力全保留。

**必须完成**：
1. 10 平台个人网盘两端完整链路：目录浏览/路径导航/配额、列表缩略图与开关、新建文件夹、重命名、移动（目录选择）、删除、多选批量移动/删除/创建分享、取个人网盘直链（产出 `DirectDownloadLink`）。
2. 上传到个人网盘（10 平台，两端）：多选、进度、取消、分平台签名/分块/续传；Windows 端补齐原先缺失的上传；`UploadRunner`/`UploadIo`/`UploadSigning`/`UploadSource` 分层。
3. 分享转存到个人网盘 + 创建分享（有效期/提取码按能力矩阵：可选/必填/自动/服务端生成；不支持平台显示原因）。
4. 个人网盘文件在线预览入口（图片/文本/音视频）：Android 用 Media3/Coil，Windows 调用 AI-2 `PreviewService`。
5. Android 系统能力：前台下载服务+通知进度/速度/操作+锁屏继续、快捷设置磁贴、轻量悬浮解析、深链接/打开方式/系统分享/选中文本 + 按平台开关、权限引导/电池优化/SAF 下载目录、APK 安装（含旧系统兼容）、相册/MediaStore 媒体集合保存与真实 MIME 打开、图标/动态取色资源适配、崩溃测试页跳转。
6. 能力矩阵以 Flutter `DriveProvider` 为蓝本落成 Kotlin `CloudCapabilities`/`CloudProvider`，两端一致。

**独占目录**：`core/**/cloud/**`、`core/**/upload/**`；`androidApp/**/features/{drive,upload,preview}/**`、`androidApp/**/platform/android/**`；`windowsApp/**/features/{cloud,upload}/**`。
**参考源码**：`references/YunX`（`data/upload/*`、各 API `upload(...)`、`*CloudScreen.kt`、`DownloadService.kt`、`DownloadTileService.kt`、`FloatResolveActivity.kt`、`PermissionState/StorageDirs/DeepLinks`、`ui/preview/*`、`MediaStore` 保存逻辑）；`references/yunx_flutter`（`drive_provider.dart` + 10 个 provider、`cloud_drive_page.dart`、`upload_*.dart`、`ui/cloud/*`、`system/*`）；`references/YunX-Desktop`（`*CloudScreen`/`*CloudViewModel`/SaveSheet 补桌面缺口）。
**验收**：10 平台个人网盘 11 项能力矩阵通过或明确不支持原因；上传/转存/创建分享/直链两端实测通过；Android 系统能力逐项冒烟；与设置项（缩略图/多行文件名/排序/隐藏未登录/完成后打开文件夹）联动正确。

---

## AI-4｜下载与合轨增强（20%）

**目标**：完成全部下载引擎、直链下载管线、P2P、百度 P2P、HLS/DASH 合轨、Live Photo、音轨抽取、下载调试与下载设置页面。

**必须完成**：
1. 内置 Range 下载器：分片并发/断点续传/重试/暂停不覆盖完成态、全局限速、按平台线程数（最高 512）、任务并发、慢连接抢占阈值/时长、单线程/多线程直写（`.part/.plan/.done`）、HTTP/2、读缓冲 16–4096KB、分片级+全量 SHA-256、失败置顶、任务分组/列表布局/按时间混排。
2. 直链下载管线：消费第 1/3 项 `DirectDownloadLink`/`DownloadRequest`，支持 headers/Referer/Cookie/fallbackUrls/镜像回退、C1 多账号下载与 C2 单文件多源分片（二次确认）；支持粘贴 http(s) 直链直接下载。
3. Gopeed 引擎：REST 客户端、任务 CRUD/暂停继续、maxRunning/代理/连接数同步、真实连接数、内核官方下载+sha256+本地导入/更新/重启/卸载、不做种；Windows 调用 AI-2 进程宿主，Android 用 in-process AAR。
4. P2P：磁力/ed2k/本地 `.torrent` 分流、Tracker 列表管理、DHT 开关、peer 概览；两端补齐（Android 原仅 magnet）。
5. 百度 P2P：CDN/P2P 模式、1MiB 分片 CRC/MD5/解密、AES-GCM 快照、失败回退 CDN 保留续传、SSRF 过滤（POP 仅公网单播）、下载签名、快照复制二次确认、日志脱敏。
6. HLS 下载/合并、B 站 DASH 合轨（Android Media3；Windows 自研 `DashMuxer`+`FfmpegMuxer`，“合并/仅音频/仅视频/分别保存”）、微博/抖音 Live Photo 合成、仅音频抽取 `.m4a`（Android Media3；Windows FFmpeg+Java 回退）。
7. 下载调试：任务事件流、调试页（资源/线程表/重连/日志/复制/导出）；下载页、引擎管理页、Tracker 页、实验性功能页（消费 AI-5 设置 schema）。

**独占目录**：`core/**/download/**`、`core/**/p2p/**`、`core/**/gopeed/**`、`core/**/mux/**`；`androidApp/**/features/download/**`、`androidApp/**/platform/download/**`；`windowsApp/**/features/download/**`、`windowsApp/**/platform/download/**`（进程宿主调用 AI-2 接口）。
**参考源码**：`references/YunX`（`data/download/*`、`data/gopeed/*`、`DownloadScreen/DownloadDebugScreen/DownloadEngineScreen/MultiAccountDownloadScreen`）；`references/YunX-Desktop`（`DirectPartManifest/DownloadTuning/DownloadGrouping/DownloadListLayout/FfmpegMuxer/VideoDownloads`、`GopeedKernelProvisioner`、`TrackerListScreen`、`ExperimentalFeaturesScreen`、`DownloadDebugScreen`）；`references/yunx_flutter`（下载页交互/批量分组对照）。
**验收**：内置/Gopeed/百度 P2P/磁力/ed2k/torrent 下载通过模拟或真机用例；断点续传/直写/校验/合轨（MP4 可播放且音画同步）/Live Photo/音轨抽取/命名与魔数纠正单测覆盖；下载调试与实验性设置生效；敏感头不落日志、不做种。

---

## AI-5｜管理设置与统一配置/迁移/诊断（20%，MainAgent 自己）

**目标**：统一设置模型与全部管理页面、多语言/主题、存储安全、旧三端迁移、诊断日志、公告/支持/引导等通用页面。

**必须完成**：
1. `core/api/Settings.kt` 统一 schema：全部设置键名、类型、默认值、范围校验、二次确认、重置默认；覆盖网盘（缩略图开关/多行文件名/隐藏未登录/网盘排序/完成后打开文件夹）、下载（引擎/Gopeed/线程/并发/限速/目录/C1C2/实验性/直写/HTTP2/读缓冲/慢抢占/全量SHA/下载调试/home快捷键）、网络更新（代理/镜像模式/预发布/强制版本/忽略版本/更新说明）、存储安全（三目录/数据库加密等级/备份入口/忽略SSL）、界面（5语言/主题/动态取色/图标变体/剪贴板/引导/窗口/托盘/渲染后端/FFmpeg 引擎）、Android 专属（锁屏继续/通知速度/权限/磁贴等）、诊断开关。
2. 两端全部设置/管理页面：设置主页及二级页（下载、线程、网络与更新、存储目录、引擎/实验性/调试入口、链接打开、语言、主题、关于、支持开发者、公告、首次引导、认证备份导入导出、日志/诊断导出）；两端一致语义，平台专属项按平台显示。
3. 旧三端迁移：Android `yunx.db`/SharedPreferences/Keystore 凭证；Flutter `legacy_migrator` 旧 Room/Preference/`.yunx`；Windows `%USERPROFILE%\.yunx-desktop`/便携版 `data/`/旧注册表 `.properties` 迁移（两次启动校验）；`yunx.db` schema/DAO 迁移框架、设置 schema 版本迁移与测试 fixture。
4. 多语言 5 种（简中/繁中/英/日/法）+ 主题/动态取色/图标变体：以 Android `values-*` 为底本抽取桌面硬编码中文，分功能资源文件合并校验。
5. 诊断日志框架：六模块（db/crypto/download/webview/network/operation）、轮转（2MB×5/模块，总量10MB）、限流（300行/秒）、脱敏（Authorization/Token/快照）、关闭零落盘、zip 导出、运行/崩溃日志页。
6. 公告系统（列表/详情/启动弹窗/未读角标）、支持开发者（网络失败本地兜底/赞赏码保存）、关于页、首次引导页；提供 `SettingsStore`、`DiagnosticLog` 给其他 4 项使用。

**独占目录**：`core/**/settings/**`、`core/**/storage/**`、`core/**/diagnostics/**`、`core/**/i18n/**`、`core/**/announcement/**`、`core/**/support/**`；`androidApp/**/features/{settings,support,announcements,onboarding,theme,about}/**`；`windowsApp/**/features/{settings,support,announcements,onboarding,theme,about}/**`；`resources/strings_*` 合并校验、`core/**/storage/migrations/**`。
**参考源码**：`references/YunX`（`SettingsRepository`、`DiagnosticLog/LogExporter/LogRedactor`、`data/announcement/*`、`SettingsScreen/LanguageScreen/ThemeScreen/OnboardingScreen/AboutScreen/SupportScreen/Announcement*/NetworkUpdateScreen`、`res/values*`）；`references/YunX-Desktop`（`SettingsRepository`、`StorageMigrator`、`DbEncryptionManager/DbKeyStore`、`UpdateChecker`、`DiagnosticLog`、`ui/screens/{Settings,Theme,StorageDirectory,About,Support,Onboarding,Announcement*,DownloadEngine/Experimental/DownloadDebug 入口}`、`data/announcement/*`）；`references/yunx_flutter`（`app_settings.dart`、`legacy_migrator.dart`、`settings/*`、`support/*`、`announcements/*`、`backup/*`）。
**验收**：设置 schema/默认值/迁移/多语言资源完整度测试通过；两端设置页逐项可读写且平台专属项正确显示；旧三端迁移 fixture 通过；诊断六模块轮转/脱敏/zip 测试通过；公告/支持/关于/引导可用；公共接口被其余四项调用正常。

---

## 输出格式（5 个 AI 统一）

每人只交 `output/AI-X/`：
1. `files/` 按统一工程相对路径放新增/修改的完整文件（或 `patch.diff`）；
2. `CHANGES.md`（改动、功能来源文件、未完成/风险）；
3. `TEST_REPORT.md`（测试/构建命令与结果）；
4. 如需改公共接口，写 `CONTRACT_CHANGES.md`（原签名→新签名→影响项）。

主 AI 合并顺序：AI-5 → AI-1 → AI-4 → AI-3 → AI-2，随后统一构建 Android/Windows、跑功能矩阵与旧数据迁移验收。
