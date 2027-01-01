# 云析 YunX 三端融合方案与差异清单

- 生成日期：2027-01-01
- 范围：`CYQawa/YunX`（Android 原版）、`CYQawa/yunx_flutter`（Flutter 版）、`tidain/YunX-Desktop`（Windows 桌面版）
- 本轮阶段：**方案与差异盘点，暂不改代码**
- 目标：三端所有功能全部融合进一套 YunX 工程，Android 与 Windows 两端都保留/补齐各自能力，不删功能、不降级任何一端现有体验。

---

## 1. 结论先行

1. **推荐路线：Kotlin 共享核心（KMP）+ Android 原生壳 + Windows 桌面壳**。
   - Android 原版与 Windows 桌面版本来就是两套 Kotlin/Jetpack Compose 代码，数据层、网络层、解析器高度同源，且共用 `yunx.db` schema（桌面 schema 即 Room v13 最终形态），合并成本远低于把两端重写成 Flutter。
   - Flutter 版作为**功能参考与迁移来源**：把它的个人网盘能力抽象、上传链路、解析历史、链接唤起、跨平台设置等独有/更完整实现搬进 Kotlin 融合版；不再让 Dart 版承担 Windows 原生能力（JCEF、ffplay、托盘、浏览器插件、Windows 通知等）。
   - 不建议把三套代码同时塞进 `QWDownloadManager`：Kw/Flutter 与 Kotlin/Compose 技术栈冲突大，会额外增加 30–60 人日和长期双栈维护成本。先产出独立统一的 YunX，后续需要时再通过协议层/插件层对接 QWDownloadManager。

2. **三端源码基线合计约 28.1 万行**：
   - Android 原版：103,558 行 Kotlin/KTS（355 文件）
   - Windows 桌面版：100,363 行 Kotlin/KTS（338 文件）
   - Flutter 版：75,540 行 Dart（266 文件）+ 1,700 行 Kotlin（4 文件）

3. **融合后统一能力盘子**：
   - 10 个网盘：夸克、UC、迅雷、百度、139、123、115、光鸭、蓝奏云、蓝奏云优享版
   - 8 个视频/内容平台：抖音、快手、微博、小红书、AcFun、哔哩哔哩、Pixiv、**微信公众平台（原仅 Android 有，融合补入）**
   - GitHub（仓库/账号/文件/Release/raw/README/私有仓库）
   - P2P：磁力、`.torrent` 种子、ed2k（经 Gopeed 引擎）
   - 个人网盘：浏览、缩略图、上传、新建文件夹、重命名、移动、删除、取直链、转存、创建分享、配额、批量操作
   - 下载增强：内置 Range 分片、Gopeed、百度 P2P、HLS、B 站 DASH 合轨、Live Photo、仅音频抽取、分片/全量 SHA-256、直写、实验性参数、下载调试与诊断日志

4. **主要缺口一目了然**：
   - **Windows 桌面端缺**：个人网盘上传/缩略图/网盘文件在线预览；完整解析历史（目前只有 1 小时去重链接历史）；微信解析、139 口令、小红书全码流、微博原图、B 站逐 P 全展开、详细命名/批量文件夹、文件名归一化、文件头扩展名纠正、单文件音轨抽取、5 语言多语言、云盘缩略图开关/多行文件名/未登录隐藏/网盘排序等设置。
   - **Android 端缺（跨平台能力部分）**：桌面端较新的 GitHub 镜像自动测速/固定镜像/Device Flow/私有仓库只读、P2P 的 ed2k/`.torrent`/Tracker 列表/DHT/peer 概览、部分实验性参数（HTTP/2、读缓冲、单/多线程直写）。Windows 专属的托盘/JCEF/ffplay/浏览器插件/便携安装等按平台保留，不要求 Android 复刻。
   - **Flutter 版缺**：B 站 DASH 合轨、Live Photo、百度 P2P、磁力/BT/ed2k 完整 P2P、GitHub 实际实现、微信解析、139 口令、小红书多码流、微博原图、B 站多 P、详细命名、文件名归一化/扩展名纠正、音轨抽取、下载调试/诊断分模块、C1/C2 多账号下载、多语言；但它的个人网盘能力接口、上传/转存/分享能力矩阵、解析历史、链接唤起与设置项实现可作为融合输入。

5. **预计工作量**：单人全职约 **22–30 人日（约 4.5–6 周）**，其中共享核心与 Android 回归约 1.5–2 周，Windows 补齐与 Flutter 独有功能迁移约 2–2.5 周，测试/打包/迁移验收约 1 周。若只先做“共享核心 + 两端主链路跑通”的 MVP，约 **1.5–2 周**。

---

## 2. 三端基线

| 项目 | 仓库 / 提交 | 日期 | 技术栈 | 代码规模 | 当前定位 |
|---|---|---|---|---|---|
| Android 原版 | `CYQawa/YunX` `master` / `ae85eb0`；versionName 1.3.1，versionCode 15 | 2026-12-25 | Kotlin 2.1、Jetpack Compose Material3 Expressive、Room、OkHttp、Media3/ExoPlayer、Coil | 355 文件 / 103,558 行 | 功能最全，上游主线；微信解析、解析历史、多语言、个人盘上传/缩略图/预览等最新功能都在这里 |
| Flutter 版 | `CYQawa/yunx_flutter` `flutter` / `91fbee5`；1.0.0-beta+1 | 2026-12-13 | Flutter 3.50 / Dart 3.14、Drift/sqlite3、Dio、media_kit、WebView2/Android WebView、Gopeed AAR/DLL | 266 Dart + 4 Kotlin 文件 / 75,540 Dart + 1,700 Kotlin 行 | 跨 Android+Windows 的重写工程；主要功能已迁移，但落后 Android/桌面约 1 个月，缺高端下载/桌面能力 |
| Windows 桌面版 | `tidain/YunX-Desktop` `main` / `04bdd5c`；version.txt 1.3.5 | 2026-12-26 | Kotlin Compose Desktop 1.7.3、JDK 17、sqlite-jdbc、OkHttp、JCEF 132、JavaFX 17、JNA、mp4parser、jpackage/Inno Setup | 338 文件 / 100,363 行 | 官方 Windows 端；桌面原生能力、浏览器插件、GitHub 增强、下载调试/诊断最完整；但未跟上 Android 最近一批提交 |

三仓库许可证均为 **AGPL-3.0**。

---

## 3. 三端功能差异矩阵

图例：✅ 完整支持；◐ 部分支持/实现较弱；❌ 未支持；— 平台不适用。

### 3.1 解析与内容源

| # | 功能/能力 | Android | Flutter | Windows | 融合处理 |
|---|---|---|---|---|---|
| 1 | 10 个网盘分享链接 + 提取码识别 | ✅ | ✅ | ✅ | 共享 `ShareLinkParser` + 10 个 ResolveRepository |
| 2 | 夸克/UC 等免登录浏览/下载 | ✅ | ✅ | ✅ | 共享核心，保留访客提示 |
| 3 | 7 个视频平台（抖音/快手/微博/XHS/AcFun/B站/Pixiv） | ✅ | ✅ | ✅ | 共享核心 |
| 4 | 微信公众号文章与媒体直链解析 | ✅ | ❌ | ❌ | 从 Android `WechatMpParser` 移植到核心，两端 UI 补齐 |
| 5 | 139 云盘口令（`/*口令:/`、普通/中文 codeType） | ✅ | ❌ | ❌ | 从 Android `C139Kouling` 移植到核心 |
| 6 | 迅雷中文口令 + 星海口令兜底 | ✅ | ❌ | ✅ | 核心统一；Flutter 版未实现 |
| 7 | B 站多 P：展开全部 P 并逐 P 解析 | ✅ | ❌（仅第一 P） | ◐（按 `?p=N` 解析指定单 P） | 以 Android 为准，统一结果页列出全部 P 并可选择 |
| 8 | 小红书列出全部码流、可选清晰度 | ✅ | ◐（按优先级取一档） | ◐（按优先级取一档） | 以 Android 为准，核心解析输出全码流 |
| 9 | 微博图片按多规格 HEAD 探测取最大原图 | ✅ | ◐（取原图字段，无多规格探测） | ◐（取 `large`） | 从 Android `WeiboParser` 多规格探测逻辑移植 |
| 10 | GitHub 链接解析、仓库树/Release/账号仓库/README GFM | ✅ | ❌（仅枚举占位） | ✅ | 核心共享，Android 已有能力与桌面合并 |
| 11 | GitHub 镜像：自动测速选最快/固定/自定义/回退直连 | ◐（手动前缀） | ❌ | ✅（5 个 gh-proxy 镜像自动测速） | 核心共享；Android 补自动测速设置 |
| 12 | GitHub Device Flow 登录 + 私有仓库只读访问 | ❌（仅手动 Token） | ❌ | ✅（Device Flow 需配置公开 CLIENT_ID；PAT 可用） | 核心共享；Android 补入口，私有下载只走 api.github.com 不写日志/URL |
| 13 | 磁力 / `.torrent` / ed2k 链接识别与分流 | ◐（仅 magnet） | ◐（仅 magnet 报错提示） | ✅（三种全支持，含种子文件选择） | 以桌面 `MagnetLink` 为准，两端补齐 |
| 14 | 详细文件命名（平台_作者(@ID)_标题_时间_类型_序号）+ 批量下载新建文件夹 | ✅ | ❌ | ❌ | 从 Android `MediaNaming` 移植到核心与两端设置 |
| 15 | 下载文件名归一化（`x.apk (1)`、`x.md.txt` 修复） | ✅ | ❌ | ❌ | 纯函数移植到共享核心 `DownloadFileNames` |
| 16 | 按文件头魔数纠正图片扩展名 | ✅ | ❌ | ❌ | 纯函数移植到核心 `MediaTypeSniffer` |
| 17 | 仅音频：从单文件视频无损抽出 `.m4a` 音轨 | ✅（MediaExtractor + MediaMuxer） | ❌ | ◐（仅 DASH 分轨的“仅音频”选项） | 核心定义 `AudioExtractor` 接口：Android 用 Media3，Windows 用 FFmpeg `-vn -c copy`，无 FFmpeg 时 Java 回退 |

### 3.2 账号、登录与备份

| # | 功能/能力 | Android | Flutter | Windows | 融合处理 |
|---|---|---|---|---|---|
| 18 | 网盘网页登录/WEB Cookie/手动 Cookie/账号密码/短信/JWT | ✅ | ✅ | ✅ | 共享登录协议与账号仓库；UI 壳分别用 Android WebView / 桌面 JCEF |
| 19 | 一键导入本机浏览器 Cookie（Chrome/Edge/Firefox/360/QQ，DPAPI 解密） | — | — | ✅ | Windows 壳保留（`BrowserCookieImporter`） |
| 20 | GitHub 登录（PAT / Device Flow） | ✅（PAT） | ❌ | ✅（PAT + 可配置 Device Flow） | 核心统一 Token 存储；两端 UI 补 Device Flow 入口 |
| 21 | 多账号：主账号、备注、排序、退出、凭证失效自愈 | ✅ | ✅ | ✅ | 共享核心与账号页，保留各端排序/备注交互 |
| 22 | 认证备份 `.yunx`（PBKDF2 + AES-GCM），跨设备导入 | ✅ | ✅ | ✅ | 必须保持格式互通，兼容旧三端导出文件；含网盘+视频账号、主账号/备注 |
| 23 | 凭证加密：Android Keystore / 本地密钥 / Windows DPAPI | ✅ | ◐（AES 存储） | ✅（AES-GCM + 本地密钥/DPAPI 档） | 共享加密接口，各平台 actual 实现 |
| 24 | 数据库加密等级（宽松/普通/较为严格） | ◐（Keystore 保护凭证） | ❌ | ✅ | Windows 保留三档；统一设置 schema，Android 映射为 Keystore 保护等级，后续可补 SQLCipher |

### 3.3 个人网盘（10 平台）

| # | 功能/能力 | Android | Flutter | Windows | 融合处理 |
|---|---|---|---|---|---|
| 25 | 个人网盘目录浏览、路径导航、配额显示 | ✅ | ✅ | ✅ | 共享 Repository + 平台 UI |
| 26 | 列表缩略图与“列表缩略图”开关 | ✅ | ✅ | ❌ | Windows 补缩略图加载与开关 |
| 27 | 新建文件夹、重命名、移动、删除（单条 + 多选批量） | ✅ | ✅ | ✅ | 共享能力接口，UI 统一 |
| 28 | 上传文件到个人网盘（10 平台，多选、进度、取消、签名） | ✅ | ✅ | ❌ | 从 Android/Flutter 合成 `UploadRunner`/`UploadIo`/`UploadSigning`/`UploadSource` 与 10 个平台上传 API，桌面补 UI |
| 29 | 分享转存到个人网盘（按平台能力） | ✅ | ✅ | ✅ | 核心共享，保留 `supportsShareSave` 与不支持原因 |
| 30 | 创建分享：有效期档位 + 提取码规则（可选/必须/自动/服务端生成） | ✅ | ✅ | ✅ | 以 Flutter `DriveProvider` 能力矩阵为契约，10 平台统一 |
| 31 | 个人网盘文件在线预览（图片/文本/音视频） | ✅ | ✅ | ❌（仅视频解析结果预览，不覆盖网盘列表） | Windows 补网盘文件预览入口，复用 ffplay/JavaFX/ImageViewer；Android 用 Media3 |
| 32 | 个人网盘文件取直链/下载 | ✅ | ✅ | ✅ | 共享 |

### 3.4 下载、合轨与 P2P

| # | 功能/能力 | Android | Flutter | Windows | 融合处理 |
|---|---|---|---|---|---|
| 33 | 内置 Range 分片并发、断点续传、失败重试 | ✅ | ✅ | ✅ | 共享核心 `DownloadManager` 策略层 |
| 34 | 线程数按平台设置、最高 512、任务并发控制、全局限速 | ✅ | ◐（线程/并发有；限速未提供） | ✅ | 以 Android/桌面合并逻辑为准，共享设置 |
| 35 | Gopeed 内核下载（HTTP/HLS/BT/ed2k） | ✅（导入 AAR，借 `libgojni.so` 进程内调用） | ✅（内置 AAR/DLL 自动启动） | ✅（`gopeed.exe` 子进程） | 共享 REST 客户端与任务编排；Android 用 in-process AAR，Windows 用 exe 子进程 |
| 36 | 下载引擎管理页：官方下载/本地导入/更新/重启/卸载 | ✅ | ◐（无独立内核管理页） | ✅ | 两端统一引擎管理页；内核来源走官方 Release 校验 sha256 |
| 37 | P2P 磁力下载 | ✅ | ❌ | ✅ | 核心 `MagnetLink` + Gopeed |
| 38 | P2P ed2k / 本地 `.torrent` 种子文件 | ❌ | ❌ | ✅ | 核心补 ed2k/torrent 解析与种子选择器，Android 补齐 |
| 39 | BT Tracker 列表管理、DHT 开关、peer 概览 | ❌ | ❌ | ✅ | 核心补 settings + Gopeed config 同步，两端 UI |
| 40 | 百度 P2P 下载（CDN/P2P 切换、1MiB 分片 CRC/MD5、AES-GCM 快照、失败回退 CDN、SSRF 过滤） | ✅ | ❌ | ✅ | 核心共享，Flutter 不再重复实现；两端保留安全策略 |
| 41 | HLS 分片下载与合并 | ✅ | ✅ | ✅ | 共享 `HlsDownloader` 策略，平台文件写入适配 |
| 42 | B 站 DASH 高清合轨（自研 mp4 重封装 / FFmpeg `-c copy`） | ✅（Media3 MediaMuxer） | ❌（走单文件直链） | ✅（自研 `DashMuxer` + `FfmpegMuxer`） | 核心定义合轨接口：Windows 保留自研+FFmpeg；Android 用 Media3；两端 UI 都有“合并/仅音频/仅视频/分别保存” |
| 43 | 微博/抖音 Live Photo 合成（动态照片/静图/视频可选） | ✅ | ❌（按静图保存） | ✅ | 核心 `MotionPhotoWriter` 共用 |
| 44 | AcFun HLS 边下边播（TS→fMP4 自研重封装） | ◐（Media3 原生 HLS 播放） | ◐（media_kit HLS） | ✅（自研 `HlsFmp4Streamer`） | Windows 保留实现；统一预览会话接口，Android 用原生 HLS |
| 45 | 分片级 SHA-256 + 可选全量 SHA-256 | ✅ | ❌ | ✅ | 核心下载流程共享，调试面板可见全量摘要 |
| 46 | 单线程直写 / 多线程直写（`.part`/`.plan`/`.done`，断点逐片校验） | ❌ | ❌ | ✅ | 核心实现直写策略，两端补齐设置 |
| 47 | 实验性参数集中页（HTTP/2、读缓冲 16–4096KB、慢连接抢占、直写、主页快捷方式、一键重置） | ◐（部分参数散落设置） | ❌ | ✅ | 核心配置 schema；两端提供统一实验性设置页，慢连接抢占 Android/Windows 共用 |
| 48 | 下载自动归组/文件夹分组、失败任务置顶、按时间混排 | ✅ | ◐（有批量分组/进度） | ✅ | 核心任务视图模型统一 |
| 49 | 下载调试：按任务事件流、线程表、重连、复制快照、导出完整下载日志 | ✅ | ❌ | ✅ | 核心调试日志与 UI 共用 |
| 50 | 诊断日志六模块（db/crypto/download/webview/network/operation）、分文件轮转、zip 导出、脱敏 | ✅ | ◐（运行日志/脱敏，未分模块） | ✅ | 核心诊断日志框架，平台 WebView/JCEF/Cookie 适配 |
| 51 | 多账号下载 C1 / 单文件多源分片 C2（实验性，二次确认） | ✅ | ❌ | ✅ | 核心 `DownloadSource`/`DirectPartManifest` 共享，两端都有实验性开关 |

### 3.5 在线预览与播放器

| # | 功能/能力 | Android | Flutter | Windows | 融合处理 |
|---|---|---|---|---|---|
| 52 | 图片/文本/音视频在线预览，自动带 Referer/UA/Cookie | ✅（Media3/Coil/CloudPreview） | ✅（media_kit + 图片/文本页） | ✅（ffplay/JavaFX + 本地代理注入请求头） | 核心统一预览数据模型与请求头；播放器按平台适配 |
| 53 | 播放器手势/键盘快捷键/倍速/全屏/进度拖动 | ✅（Media3 基础控制） | ✅（手势、键盘快捷键完善） | ✅（ffplay/JavaFX 控制条、seek 重启、全屏） | 把 Flutter 手势/键盘体验补到 Android/Windows 播放器 UI |
| 54 | 视频引擎 FFmpeg 在线下载/更新/卸载（应用私有目录，不改 PATH） | — | — | ✅ | Windows 保留；Android 用 Media3 不需要 |
| 55 | 内嵌 Chromium 登录（JCEF）与真实桌面 UA | — | ❌（用 WebView2） | ✅ | Windows 保留 JCEF，不用 Flutter WebView2 替换 |

### 3.6 系统集成、界面、设置与运维

| # | 功能/能力 | Android | Flutter | Windows | 融合处理 |
|---|---|---|---|---|---|
| 56 | 多语言界面（简体/繁体中文、英语、日语、法语，5 种） | ✅ | ❌ | ❌ | 共享 i18n 资源；以 Android `values-*` 翻译为底，Windows 全量替换硬编码中文 |
| 57 | Material3 Expressive、动态取色、图标变体、语言/主题页 | ✅ | ◐（主题色/图标变体，有语言占位未接入） | ◐（主题色/深色，无多语言） | 两端各自保留平台外观；主题色/语言设置语义共享 |
| 58 | Android 前台下载服务、通知进度/速度、锁屏继续、完成通知 | ✅ | ✅ | —（桌面用 Windows Toast + 阻止休眠） | Android 壳保留；Windows 壳用桌面方案等价 |
| 59 | Android 快捷设置磁贴 + 轻量悬浮解析 | ✅ | ❌ | — | Android 壳保留（`DownloadTileService`/`FloatResolveActivity`） |
| 60 | Android 深链接/打开方式/系统分享/选中文本 + 13 项开关 | ✅ | ✅ | —（桌面用剪贴板检测 + 拖拽/命令行） | Android 壳保留，`LinkOpenTarget` 等设置迁移到共享设置模型 |
| 61 | Android 权限引导/电池优化/SAF 自定义下载目录/APK 安装/相册媒体集合 | ✅ | ✅ | —（桌面用原生文件对话框、资源管理器定位） | Android 壳保留；Windows 用 `Known Folder` + `IFileDialog` + `explorer /select` |
| 62 | Android 安装包完整性/二次打包特征检测 | ✅ | ❌ | — | Android 壳保留安全检测 |
| 63 | 崩溃捕获页/崩溃日志 | ✅ | ✅ | ✅ | 共享日志接口 |
| 64 | Windows 系统托盘、Win32 原生菜单、深色菜单桥接、关闭行为、窗口位置、启动/关闭过渡、渲染后端切换 | — | ❌ | ✅ | Windows 壳保留（`TrayManager`/`darkmode.dll`/`PositionPicker` 等） |
| 65 | Windows Toast 通知聚合/原地刷新/送达自检/AUMID 兜底/下载阻止休眠 | — | ❌（Android 用前台通知） | ✅ | Windows 壳保留（`WindowsToastNotifier`/`WindowsKeepAwake`） |
| 66 | 浏览器插件（MV3）+ 本机回环桥（资源嗅探/接管/归还冷却/视频卡片） | — | ❌ | ✅ | Windows 壳 + `browser-extension/` 整体保留 |
| 67 | Windows 便携版/安装版打包（jlink/jpackage/Inno Setup/launcher/picker） | — | ❌ | ✅ | Windows 壳保留 |
| 68 | 储存目录集中管理（下载/缓存/数据库位置，自动搬迁） | ◐（有 StorageDirs，无桌面级切换页） | ◐（仅下载目录） | ✅ | 共享设置 schema；Android 映射 SAF/内部目录，Windows 保留完整三目录搬迁 |
| 69 | 网络代理（直连/系统/手动）与 GitHub 镜像 | ✅（HTTP 代理） | ❌ | ✅（系统/手动/直连） | 核心网络客户端统一读取代理配置；Windows 补系统代理，Android 保留手动代理 |
| 70 | 更新检测：启动/手动、预发布、强制版本、Markdown 更新说明、Beta 标记 | ✅（预发布/镜像/代理页） | ◐ | ✅ | 共享更新协议与 UI 状态，平台安装包选择适配 |
| 71 | 公告、书签、首次引导、支持开发者、主题设置 | ✅ | ✅ | ✅ | 共享 core + 各端 UI；保留 Flutter 开发者列表失败本地兜底 |
| 72 | 网盘排序、隐藏未登录网盘、文件名多行显示、云盘缩略图开关、完成后打开文件夹 | ✅ | ✅ | ❌（仅部分） | 补进共享设置与 Windows 设置页 |
| 73 | Windows 偏好本地 `.properties` + 便携迁移 + 旧注册表两次启动迁移 | — | ❌ | ✅ | Windows 壳保留（`StorageMigrator`/`FilePreferences`） |
| 74 | 主页快捷方式/收藏置顶 | ✅ | ◐（书签置顶） | ✅（实验性开关） | 共享书签模型 + 两端 UI |

---

## 4. 三端各自独有功能清单（必须保留，不降级）

### 4.1 Android 原版独有/领先（融合后 Android 端保留，能共享的进核心）

- 微信公众平台文章与媒体解析（`WechatMpParser`，8 个视频/内容平台最后一块拼图）
- 139 云盘中文/普通口令解析（`C139Kouling`）
- B 站多 P 逐 P 全展开（`BilibiliParser`）
- 小红书全部码流列出、结果页可选清晰度
- 微博多规格 HEAD 探测最大原图
- 详细文件命名 + 批量下载新建文件夹
- 下载文件名归一化、按文件头纠正图片扩展名
- 单文件“只要音频”无损抽取 `.m4a`（`AudioExtractor`）
- 完整解析历史页（搜索、分类、复制链接/提取码、再次解析、删除/清空、主页收藏）
- 5 种语言（简中/繁中/英/日/法）
- Android 系统能力：前台下载服务、锁屏继续、通知进度、快捷设置磁贴、悬浮解析窗、深链接/分享/选中文本 + 13 项开关、权限引导、SAF 目录、APK 安装、相册媒体集合保存
- Material3 Expressive、动态取色、应用图标变体、语言页
- 安装包完整性/二次打包特征检测

### 4.2 Windows 桌面版独有/领先（融合后 Windows 端保留，跨平台能力核心化）

- 浏览器插件 MV3 + 本机回环桥（37021–37030，随机 token）：资源嗅探/分类预览、接管下载、归还浏览器下载 + eTLD+1 5 分钟冷却、视频卡片
- JCEF 132 内嵌 Chromium 登录 + 自动读 Cookie + 浏览器 Cookie 一键导入（DPAPI）
- GitHub 增强：Device Flow、私有仓库只读、仓库树/Release/用户仓库/README GFM、5 镜像自动测速与固定/自定义
- ffplay 真边下边播 + JavaFX 兜底 + FFmpeg 引擎在线下载/更新/卸载 + AcFun HLS TS→fMP4 边下边播 + B 站分轨单文件预览
- Windows 原生集成：托盘 + Win32 深色菜单、关闭行为、启动位置、窗口淡入淡出、原生文件对话框、Known Folder、剪贴板分享链接弹窗、常驻滚动条、渲染后端切换
- Windows 通知中心 Toast 聚合/原地刷新/送达自检/AUMID 兜底 + 阻止休眠
- 下载增强：分片/全量 SHA-256、单/多线程直写、实验性参数页（HTTP/2、读缓冲、慢连接抢占、直写、主页快捷方式、重置）
- 下载调试面板（任务事件流、线程表、重连、复制/导出）、诊断日志六模块 zip、日志脱敏
- 百度 P2P 协议与安全策略、P2P 的 ed2k/`.torrent`/Tracker 列表/DHT/peer 概览
- Gopeed 引擎管理页（官方下载/导入/更新/重启/卸载、真实连接数、代理/并发同步）
- 储存目录三位置管理 + 数据库加密等级 + 便携版偏好迁移（不写注册表）
- 系统/手动/直连代理、启动/手动更新检测、预发布/强制版本、Markdown 更新说明
- 便携版/安装版/Inno Setup/jlink/jpackage/launcher/picker 完整打包链路

### 4.3 Flutter 版独有/更完整（抽取进融合版，不保留第二套运行时）

- 统一 `DriveProvider` 能力矩阵：`supportsGuestBrowse/Download/Cloud/ShareCreate/ShareSave/Upload`、`rootFid`、`cloudFolderId`、`shareExpireOptions`、`SharePasscodeMode`（optional/required/requiredOrAuto/serverGenerated）
- 跨 Android/Windows 的个人网盘完整链路实现（目录、缩略图、上传、多选移动/删除/创建分享、转存），可作为 Android 上传与桌面补上传的对照实现
- 上传链路组件：`upload_picker` / `upload_runner` / `upload_io` / `upload_http` / `upload_models` 的能力分层与取消/进度处理
- 解析历史仓库：最多 200 条、关键词搜索、分类筛选、复制链接/提取码、再次解析、删除/清空
- 链接唤起：Android 浏览器“打开方式”/系统分享/选中文本 + 按平台启停的 `LinkOpenPage`
- 跨平台 `.yunx` 认证备份与旧 Room 数据迁移（`legacy_migrator.dart`）
- 播放器体验：media_kit 自动带 Referer/UA/Cookie、HLS、倍速/音量/全屏/手势/键盘快捷键
- Windows 适配：双栏欢迎页、固定侧边导航、WebView2 登录、下载目录选择、完成后资源管理器定位（其中 WebView2/media_kit 由更强的 JCEF/ffplay 替代，仅吸收交互细节）
- 设置细节：列表缩略图开关、文件名多行显示、未登录网盘隐藏、网盘排序、完成后打开文件夹、开发者列表网络失败本地兜底
- 崩溃页/崩溃测试入口、运行日志与脱敏、应用图标变体/主题色选择（Android 已有，桌面补齐对应设置项）

---

## 5. 推荐融合架构

### 5.1 总体形态：一个仓库、一个共享核心、两端完整应用

```text
YunX/
├─ settings.gradle.kts
├─ build.gradle.kts
├─ core/                         # Kotlin Multiplatform 共享核心
│  ├─ commonMain/                # 模型、解析器、网络协议、账号仓库接口、备份、上传、命名、下载策略、P2P、百度 P2P、诊断日志、设置 schema、i18n key
│  ├─ androidMain/               # Android actual：Room/Keystore/Media3/MediaStore/SAF/WorkManager 等
│  └─ jvmMain/                   # Windows actual：sqlite-jdbc/本地密钥/DPAPI/文件对话框适配等
├─ androidApp/                   # Jetpack Compose Material3 Expressive 壳
│  └─ 现有 Android 原版 UI + 全部 Android 系统能力
├─ windowsApp/                   # Compose Desktop 壳
│  ├─ JCEF / ffplay / JavaFX / Tray / Toast / Native Dialogs / SystemProxy
│  └─ 现有桌面 UI + 补齐功能
├─ browser-extension/            # 桌面浏览器插件（原样保留）
├─ packaging/windows/            # jlink / jpackage / Inno Setup / portable 脚本
├─ docs/                         # 功能矩阵、构建、使用、差异与验收
└─ tools/                        # CI、校验、翻译资源同步
```

### 5.2 分层边界

| 层 | 放入 `core`（共享） | 留在平台壳（actual/适配） |
|---|---|---|
| 网络与协议 | 10 网盘 API 封装、7+微信视频解析、GitHub API/解析/镜像、口令解析、P2P/百度 P2P 协议、代理选择、日志脱敏 | OkHttp 引擎差异很小可直接共用；Windows JCEF/Android WebView 登录界面 |
| 数据与账号 | 账号模型、多账号、凭证加密接口、备份 `.yunx`、数据库 schema/DAO 接口、上传 Runner/签名 | Android Room/Keystore；Windows sqlite-jdbc/DPAPI/本地密钥文件；保持 `yunx.db` 兼容 |
| 下载 | 分片规划、断点策略、重试、限速、Gopeed REST 客户端、DASH/音频抽取接口、Live Photo、P2P 路由、百度 P2P、下载调试事件 | Android in-process Gopeed AAR / Media3 MediaMuxer / MediaStore；Windows gopeed.exe 子进程 / 自研 mp4parser / FFmpeg / NTFS 直写 |
| 预览 | 预览请求头注入、来源模型、预览会话协议、文本/图片加载策略 | Android Media3/Coil；Windows ffplay/JavaFX/本地回环代理/FFmpeg 引擎管理 |
| 设置与 UI 文案 | 设置项 schema、默认值、迁移、多语言资源键、5 语言翻译 | Android Compose M3 Expressive 页面；Windows Compose Desktop 页面 |
| 系统集成 | 无（平台专属） | Android：前台服务、通知、磁贴、悬浮窗、深链接、APK 安装、相册；Windows：JCEF、托盘、Toast、原生对话框、剪贴板弹窗、浏览器插件桥、便携/安装器 |

### 5.3 冲突与重复实现处理规则

| 冲突点 | 处理规则 |
|---|---|
| Android 原版 vs Windows 桌面版的重复 Kotlin 代码 | 以 Android 最新 `ae85eb0` 为准建立 `core`；把桌面新增能力（GitHub Device Flow/私有仓库/镜像测速、BrowserBridge、ffplay/HlsFmp4Streamer、StorageMigrator、DbEncryptionManager、DownloadTuning/DirectPartManifest、ExperimentalFeatures、DownloadDebug、WindowsToast/KeepAwake、TrackerList）反向并入共享/Windows 壳 |
| Flutter 版 vs Kotlin 版 | Flutter 版本不进入运行时；只抽取功能契约与 UI 细节（DriveProvider 能力矩阵、上传层、解析历史、链接打开设置、播放器手势/键盘、legacy_migrator、失败本地兜底等） |
| Windows 登录/播放器 | 保留桌面 JCEF + ffplay/JavaFX，不用 WebView2/media_kit 替换；把 Flutter 的快捷键/手势与自动请求头注入体验合并进桌面播放器控件 |
| Gopeed 内核形态 | 统一 UI/任务模型与 REST 客户端；Android 走用户导入/官方下载 AAR 的 `libgojni.so` 进程内模式，Windows 走官方 `gopeed.exe` 子进程模式；两端都保留 sha256 校验、官方 Release 来源、版本/路径展示与“不自动做种” |
| 数据格式 | Android/Windows 共享 `yunx.db` schema（桌面即 Room v13 最终形态），新增字段用增量迁移；认证备份 `.yunx` 保持 PBKDF2 + AES-GCM 格式与旧三端互通；Flutter 旧 Room 数据由移植的 `legacy_migrator` 读取 |
| UI 外观 | 两端不强行统一像素：Android 保留 Material3 Expressive，Windows 保留桌面导航/窗口/托盘；只共享业务状态、设置项和交互语义 |
| 多语言 | 以 Android 的 5 语言资源为翻译底座；抽取 Windows 全部硬编码中文到共享字符串表并补齐 5 语言；允许未翻译项回退简中 |

### 5.4 关于“并入 QWDownloadManager”选项

- 若最终目标是把云析并入 `QW351784/QWDownloadManager`：
  - 不建议直接把 Kotlin/Compose 两套 UI、JCEF、Media3 塞进 Rust/Flutter 工程；需要重写解析/账号/下载协议到 Rust/Dart 或引入 JVM/Android 桥，预估额外 **30–60 人日**，且三端（Android/Windows/Flutter）维护面膨胀。
  - 推荐先完成本方案的 YunX 统一仓库，再把云析的**协议层/解析层/账号备份格式**作为独立模块或伴随服务与 QWDownloadManager 对接；这样两边可以独立发版、互不拖慢。
- 因此本方案默认交付形态是：**独立统一 YunX 仓库**（Android APK + Windows 安装版/便携版），QWDownloadManager 对接作为后续独立议题，待拍板。

---

## 6. 分阶段实施路线与工作量

| 阶段 | 内容 | 关键交付 | 估算 |
|---|---|---|---|
| P0 基线冻结与合规 | 固化三个基线 commit、整理 LICENSE/NOTICE、把三端功能矩阵转成验收用例；建立统一仓库骨架与 Android/Windows CI | 带三端 commit hash 的基线标签、CI 能分别产出原版 APK/Windows 安装包、第三方许可清单 | 0.5–1 人日 |
| P1 共享核心抽取 | 建 `core` KMP；先抽纯 Kotlin 模块：解析器/模型/口令/GitHub/百度 P2P/P2P/下载策略/命名/脱敏/设置 schema；Android/桌面改为依赖 core，去掉重复实现 | 两端编译通过；核心单测全绿；功能与原版一致 | 3–5 人日 |
| P2 Android 壳整合与回归 | 把 Android 最新功能（微信、139 口令、解析历史、多语言、B 站多P、小红书全码流、微博原图、详细命名、音轨抽取、MediaStore、磁贴/悬浮/深链接、上传/缩略图/预览）挂到 shared core；接入桌面新增的 GitHub 增强、P2P 增强与实验性参数 | Android APK（签名/未签名）全部功能回归通过；旧 `com.yunx.app` 数据可升级/迁移 | 3–4 人日 |
| P3 Windows 壳补缺与桌面能力保留 | 在桌面壳补齐：个人网盘上传/缩略图/在线预览、完整解析历史、微信/139 口令、小红书全码流、微博原图、B 站逐 P、详细命名/批量文件夹、文件名归一化、魔数纠错、音轨抽取、5 语言；保留全部桌面独有能力（JCEF/ffplay/插件/托盘/Toast/诊断/便携） | Windows 安装版 + 便携版全功能回归通过；与 Android 的 `.yunx` 备份互通 | 6–9 人日 |
| P4 Flutter 独有体验并入 | DriveProvider 能力矩阵落到 Kotlin `CloudDriveCapabilities`；完善上传能力提示/禁用原因、解析历史搜索筛选、链接打开设置、播放器手势/键盘、legacy_migrator、桌面 UI 设置补齐（缩略图开关、多行文件名、隐藏未登录、网盘排序、完成后打开文件夹） | 功能矩阵无红项；Flutter 旧数据迁移用例通过 | 2–3 人日 |
| P5 测试、打包、迁移、文档 | 建立三端功能验收清单与自动化：核心单测 + Android instrumentation + Windows JUnit/模拟服务；打包 Android APK、Windows 安装版/便携版；写迁移说明、第三方许可、发布说明 | 发布候选版：APK/安装版/便携版齐全；验收报告与最终差异矩阵 100% 收口 | 3–4 人日 |

**合计估算：22–30 人日（约 4.5–6 周，单人全职；不含商店审核与不可预期接口风控排查）。**
加速方案：先做 P0+P1+P2 的主链路 MVP（约 8–10 人日）让 Android 融合版可装可用，再并行推进 P3/P4。

---

## 7. 验收标准（全部满足才算“三端 100% 融合”）

1. **功能矩阵 100% 收口**：本文件第 3 节每一行都有明确落点：
   - 标 ✅/共享能力：在 Android 与 Windows 两端都可操作并通过冒烟/自动化验证；
   - 标平台专属（如 Android 磁贴、Windows 托盘/插件）：对应平台完整保留，另一端以合理能力替代（Windows Toast/Android 通知、桌面剪贴板弹窗/Android 深链接）并在设置中说明；
   - 不出现“文档写了但代码没接”“菜单入口存在但点击无实现”。
2. **解析与内容平台**：10 网盘 + 8 视频/内容平台 + GitHub + 磁力/BT/ed2k 全部可解析、可下载；微信文章/139 口令/小红书全码流/微博原图/B 站逐 P 在两端结果页可验证。
3. **个人网盘**：10 平台能力矩阵与 Flutter `DriveProvider` 对齐：浏览、缩略图、上传、新建文件夹、重命名、移动、删除、转存、创建分享（提取码/有效期）、取直链、配额；不支持的平台给出明确原因。
4. **下载与合轨**：内置 Range 下载、Gopeed、百度 P2P、B 站 DASH 合轨、Live Photo、HLS、仅音频、详细命名、文件名归一化、魔数纠错、C1/C2、直写、实验性参数、下载调试、诊断 zip 在两端按平台能力可用；断点续传/暂停恢复/失败置顶不回归。
5. **账号与迁移**：三端旧数据可迁移/可导入：Android 原版 `yunx.db` 与 Keystore 凭证升级；Flutter 旧版数据经迁移器导入；Windows 旧数据目录/便携版数据与注册表迁移；`.yunx` 认证备份在 Android/Windows 互通，旧三端导出的备份可导入。
6. **界面与本地化**：Android/Windows 均有 5 语言（可回退简中），各端主题/图标/动态取色/桌面托盘等外观不降级；Flutter 中的体验细节（手势、快捷键、缩略图开关、多行文件名等）已合入。
7. **构建与发布**：CI 产出的 Android APK、Windows 安装版、Windows 便携版可独立安装/运行；版本号统一来源；`LICENSE` 与第三方许可（AGPL-3.0、Gopeed GPL-3.0 等）完整保留，源码公开可复现构建。
8. **安全与合规**：凭证/快照 AES-GCM 加密、日志脱敏、私有仓库凭证不写入任务 URL/数据库、百度 P2P 仅下载不做种且保留 SSRF 白名单、Gopeed 不做种配置、Android 完整性检测保留；不引入绕过官方正版校验的代码。

---

## 8. 风险、兼容性与合规

| 风险/问题 | 影响 | 应对 |
|---|---|---|
| 三端代码分叉、同名类多份实现 | 合并时容易引入行为回归 | P0 冻结基线；P1 先抽纯函数与数据层并用现有单测当回归网；桌面/Android 差异用 expect/actual 显式隔离 |
| Windows 多语言改造工作量大 | 桌面约 100 个界面文件、大量硬编码中文 | 以 Android 5 语言 XML 为翻译底本；先用资源提取脚本生成 key 清单与占位，分批替换，保底回退简中；把多语言放 P3 后段并行 |
| 10 平台上传协议差异 | 桌面补上传时容易漏平台/参数 | 以 Android 现有 10 平台 `upload(...)` 与 Flutter `DriveProvider` 能力矩阵为双基线；每个平台建立上传/转存/创建分享三件套冒烟用例 |
| Gopeed 内核分发与许可证 | 二进制体积、GPL/AGPL 合规、版本不一致 | 不把内核二进制硬编码进仓库；统一从 Gopeed 官方 Release 下载并校验 sha256/导入本地包；保留 Gopeed 许可证与来源说明；关闭做种 |
| JCEF/Chromium 包体与 Windows 打包 | 安装包体积、便携版首次启动解包慢 | 保持桌面现有 `JcefNativesPacker`/按需解包与排除 jogl/gluegen 策略；不在融合中换成 Flutter WebView2 |
| Android 原版签名升级 | 若新包签名与原版不同，不能覆盖安装 | 默认沿用包名与签名策略；提供 `.yunx` 备份导入与旧数据目录迁移说明；开发/CI 产物明确未签名或自有签名 |
| QWDownloadManager 并入的额外复杂度 | Rust/Flutter 与 Kotlin/Compose 双栈维护 | 先独立融合 YunX；如需并入，走协议层/伴随服务，不在首期直接合并代码库 |
| 平台专属能力无法跨端 | 用户误以为 Android 磁贴也能在 Windows 用 | 设置页按平台显示能力开关，功能矩阵和发布说明标注平台适用性，不删功能也不做假入口 |
| API 风控/上游变更 | 解析/下载随时可能失效 | 保留现有诊断日志与下载调试；把解析器按平台隔离、单测使用固定样例；后续沿用上游修复同步流程 |

---

## 9. 需要用户拍板的事项

1. **目标仓库**：是否按本方案新建统一 YunX 仓库（推荐，例如放在 GitHub 账号 `QW351784` 下），还是先改造现有某个仓库/并入 `QWDownloadManager`？
2. **Android 包名与签名**：是否沿用 `com.yunx.app` 作为融合版包名（利于升级 Android 原版数据；需处理签名兼容），还是另立包名并走备份迁移？
3. **Flutter 版处置**：融合完成后 Flutter 仓库是否停更归档、仅保留历史，还是继续作为 Android/Windows 之外的实验分支？
4. **首发范围**：是否按 P0→P2 先交付 Android 融合版 MVP，再完成 Windows 全量补齐；还是直接一次性做双端全量？

---

## 10. 实施文件索引（获批后可直接开工）

### 10.1 可直接搬入共享 `core` 的 Android 最新代码

- 解析补充：`app/src/main/kotlin/com/yunx/app/data/network/video/WechatMpParser.kt`、`data/network/C139Kouling.kt`
- B 站多 P / 小红书全码流 / 微博原图：`data/network/video/BilibiliParser.kt`、`XhsParser.kt`、`WeiboParser.kt`
- 命名与文件修正：`data/download/MediaNaming.kt`、`util/DownloadFileNames.kt`、`data/download/MediaTypeSniffer.kt`
- 音轨抽取：`data/download/AudioExtractor.kt`
- 解析历史：`data/db/HistoryDao.kt`、`HistoryEntity.kt`、`HistoryBookmark.kt`、`ui/screens/HistoryScreen.kt`、`ui/viewmodel/HistoryViewModel.kt`
- 上传：`data/upload/UploadRunner.kt`、`UploadIo.kt`、`UploadSigning.kt`、`UploadSource.kt`、`data/network/QuarkUpload.kt` 及各平台 API 的 `upload(...)`（Quark/UC/Baidu/C139/Pan123/Pan115/GuangYa/Lanzou/ILanzou/Xunlei）
- 下载增强：`data/download/DownloadManager.kt`、`DownloadSaver.kt`、`DownloadSource.kt`、`DownloadDebugLog.kt`、`ui/screens/DownloadDebugScreen.kt`
- 多账号 C1/C2：`ui/screens/MultiAccountDownloadScreen.kt`、`data/download/DownloadSource.kt`
- 多语言资源：`app/src/main/res/values/`、`values-b+zh+Hant/`、`values-en/`、`values-ja/`、`values-fr/` 及 `ui/screens/LanguageScreen.kt`

### 10.2 从 Flutter 版抽取的契约与实现参考

- 能力矩阵与参数：`yunx_flutter/lib/data/cloud/drive_provider.dart` + `lib/data/cloud/*_drive_provider.dart`
- 个人网盘页面与批量操作：`lib/features/drive/cloud_drive_page.dart`、`lib/ui/cloud/*`
- 上传链路：`lib/data/upload/upload_picker.dart`、`upload_runner.dart`、`upload_io.dart`、`upload_http.dart`、`upload_models.dart`
- 解析历史：`lib/data/history/parse_history_repository.dart`、`lib/features/history/parse_history_page.dart`
- 链接唤起/系统能力：`lib/data/system/deep_links.dart`、`link_open.dart`、`permissions_client.dart`、`gallery_saver.dart`、`lib/features/settings/link_open_page.dart`
- 播放器手势/键盘与请求头：`lib/features/player/media_playback_controller.dart`、`player_chrome.dart`
- 旧数据迁移：`lib/data/auth/legacy_migrator.dart`
- 设置项参考：`lib/data/settings/app_settings.dart`（缩略图开关、多行文件名、网盘排序、隐藏未登录、完成后打开文件夹等）

### 10.3 Windows 桌面独有代码（保留在 Windows 壳，跨端逻辑抽核心）

- 浏览器插件与桥：`browser-extension/`、`desktop/src/main/kotlin/com/yunx/app/data/bridge/BrowserBridge.kt`、`BrowserBridgeServer.kt`
- 桌面级登录：`ui/jcef/*`、`util/BrowserCookieImporter.kt`、`ui/login/CookieLoginContent.kt`、`data/network/GitHubDeviceAuth.kt`、`GitHubDownloadAuth.kt`、`GitHubMirror.kt`
- 桌面预览与引擎：`data/preview/*`（FfplayManager/HlsFmp4Streamer/Fmp4Builder/TsSegmentParser 等）、`ui/components/FfplayPlayer.kt`、`VideoPreviewOverlay.kt`、`ui/screens/DownloadEngineScreen.kt`
- Windows 原生集成：`util/TrayManager.kt`、`WindowsToastNotifier.kt`、`WindowsKeepAwake.kt`、`desktop/native/darkmode.cpp`、`ui/components/DownloadDirPicker.kt`、`ui/clipboard/ClipboardLinkPopup.kt`、`launcher/`、`picker/`、`installer/`
- 下载增强：`data/download/DownloadTuning.kt`、`DirectPartManifest.kt`、`DownloadDebugLog.kt`、`DownloadGrouping.kt`、`DownloadListLayout.kt`、`BaiduP2p*`、`MagnetLink.kt`
- 数据与设置：`data/storage/StorageMigrator.kt`、`data/security/DbEncryptionManager.kt`、`DbKeyStore.kt`、`data/network/SystemProxy.kt`、`ui/screens/ExperimentalFeaturesScreen.kt`、`StorageDirectoryScreen.kt`、`TrackerListScreen.kt`

### 10.4 参考仓库与文档

- Android 原版：https://github.com/CYQawa/YunX
- Flutter 版：https://github.com/CYQawa/yunx_flutter
- Windows 桌面版：https://github.com/tidain/YunX-Desktop
- 桌面功能清单：`YunX-Desktop/docs/FEATURES.md`
- 桌面与 Android 差异记录：`YunX-Desktop/docs/UPSTREAM-DIFF.md`

---

**当前状态：方案与差异清单已完成；尚未改动任何三端代码。** 待用户确认目标仓库与首发范围后，即可从 P0/P1 开始实施。
