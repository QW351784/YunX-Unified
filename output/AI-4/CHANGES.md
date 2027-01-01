# AI-4（下载与合轨增强）交付说明

## 1. 交付范围
按《YunX 五路并行任务分工》AI-4 独占目录实现，未修改其它 AI 独占目录（仅 `windowsApp/Main.kt` 接入下载中心入口按钮 + 路由，属主壳接线；Android Manifest 以片段 `output/AI-4/android_manifest_entries.xml` 提交给 AI-3 合并）。

### 1.1 core 共享核心（`core/src/jvmAndAndroidMain/kotlin/com/yunx/core/`）
- `download/DownloadModels.kt`：`DownloadTask`、`DownloadStatus`、`DownloadEngineKind`、`DownloadMirror`、`DownloadRuntimeConfig`、`DownloadEvent`、`DownloadTaskStore`（含 `InMemoryDownloadTaskStore`）、`DashMergeMode`。
- `download/DownloadSettings.kt`：全部 `DownloadSettingKeys`（对齐契约键）、`KeyValueStore`/`MemoryKeyValueStore`、`DownloadSettings` 默认值/范围钳制/编解码、默认 Tracker 列表。
- `download/DownloadTuning.kt`、`DownloadPathPolicy.kt`、`HttpRangePolicy.kt`（`Content-Range` 解析、重试退避、`DigestUtil` SHA-256）、`DownloadDebugLog.kt`（内存事件流 + 脱敏导出）、`DownloadGrouping.kt` / `DownloadListLayout`（根任务 + 文件夹分组、折叠/时间混排扁平化行）、`DirectPartManifest.kt`（`.plan`/`.done` 直写清单、分片哈希校验/回滚）。
- `download/ChunkDownloader.kt`：内置 Range 下载器——探测、单流/多分片并发（1..512）、断点续传、分片重试、备用链与 C2 多源分片轮转、令牌桶限速、慢连接抢占、读缓冲可配、HTTP/2 开关、分片 SHA-256 与整文件 SHA-256、共享 OkHttpClient。
- `download/DirectLinkPipeline.kt`：直链下载管线（文件名/详细命名/路径穿越防护、C1 多账号二次确认拆分、C2 多源、DASH/仅音频/Live Photo/HLS 任务类型分流）。
- `download/HlsDownloader.kt` + `HlsRequestPolicy.kt`：m3u8 master/media 解析、最佳变体、AES-128-CBC 解密、fMP4 init map、字节范围、分片重试、断点（已完成不覆盖）、仅 HTTPS 地址策略。
- `download/DownloadManager.kt`：队列调度（并发上限）、暂停/继续/取消/重试/移除/清理、任务持久化恢复（重启后运行/排队转已暂停）、`DownloadPostProcessor` 平台后处理器端口。
- `gopeed/GopeedRestClient.kt`：本地 REST 客户端（任务 CRUD、暂停/继续/删除、真实连接数/peer 概览、运行配置同步、禁做种配置）。
- `gopeed/GopeedKernelProvisioner.kt`：官方 Release 计划解析、镜像回退、sha256 校验、zip 解包 `gopeed.exe`（防 zip-slip）、本地 zip/exe 导入、卸载。
- `gopeed/GopeedEngine.kt`：进程宿主端口 `GopeedHost` + 引擎门面（启动/停止/重启/配置同步/任务创建/内核安装更新卸载）。
- `p2p/MagnetLink.kt`：磁力（40hex/32base32 btih、dn、tr、xl、so）/ed2k/种子分流与解析（本轮修复了 `xt=urn:btih` 匹配缺陷）。
- `p2p/TorrentParser.kt`：纯 Kotlin Bencode 解析/编码、infoHash SHA-1 原始切片计算、单/多文件种子（本轮修复了默认 Tracker 校验对无端口 URI 误判）。
- `p2p/TrackerList.kt`：Tracker 校验/去重/增删/重置（上限 200）、磁力补 tracker。
- `p2p/BaiduP2pDownloader.kt`：百度 P2P/CDN 下载支持层——CDN 候选过滤与回退、1MiB 分片计划、`Content-Crc`(CRC32)/`Content-MD5` 校验、AES-256-CTR 分片解密、AES-256-GCM 快照、SSRF 过滤（公网 IPv4 / https / 禁内网）、日志脱敏、失败回退 CDN 保留续传；P2P 数据面以 `BaiduSliceSource` 端口注入（无可用 P2P 节点时自动回退 CDN）。
- `mux/DashTrackPlan.kt`：DASH 合轨/仅音频/仅视频/分别保存输出规划与命名。
- `mux/MotionPhotoWriter.kt`：Live Photo 合成（JPEG + MP4，XMP `GCamera:MotionPhoto`、OPPO Exif 暗号、vivo 双文件 ID）。

### 1.2 Windows 桌面端（`windowsApp/src/main/kotlin/com/yunx/desktop/features/download/`）
- `DesktopDownloadService.kt`：设置桥适配（`SettingsBridge` → `KeyValueStore`）、文件持久化任务库 `DesktopDownloadTaskStore`（不落盘 headers）、`FfmpegMuxer`（基于 AI-2 `FfplayManager.locateFfmpeg()` 做 DASH 合轨/抽 `.m4a`/remux）、`DesktopGopeedHost`（适配 AI-2 `GopeedProcessHost`）。
- `DownloadScreen.kt`：下载中心 5 个页签——下载任务（粘贴链接/m3u8/磁力/ed2k/.torrent 入队，进度、暂停/继续、打开/移除）、Gopeed 引擎（官方下载校验安装/更新、本地导入、启停、卸载、日志路径）、下载设置（引擎、线程、并发、限速、目录、读缓冲、代理、多源、慢抢占、整文件 SHA-256、调试开关、DHT、Gopeed 连接数）、Tracker/P2P、下载调试（事件流展示、脱敏导出）。
- `Main.kt`：主壳加入「下载中心」按钮与页面路由。

### 1.3 Android 端（`androidApp/src/main/kotlin/com/yunx/android/`）
- `platform/download/AndroidDownloadPlatform.kt`：SharedPreferences 设置适配、文件任务库、`AndroidMediaMuxerPostProcessor`（MediaExtractor + MediaMuxer 实现 DASH 合轨、仅音频 `.m4a`、remux，不依赖 Media3/FFmpeg）、`AndroidDownloadManagerHolder` 单例装配。
- `platform/download/YunXDownloadKeepAliveService.kt`：前台保活服务（下载期间保持进程存活）。
- `features/download/YunXDownloadScreen.kt`：Android 下载页入口 composable（入队、任务列表、暂停/继续/移除、设置折叠面板），由 AI-3 主壳/导航接入即可。
- `output/AI-4/android_manifest_entries.xml`：需 AI-3 合并的权限与 Service 声明片段。

### 1.4 公共契约补全
- `core/src/commonMain/kotlin/com/yunx/core/api/DownloadRequest.kt`：落地冻结契约 §1.3 的 `DownloadRequest` / `DashTracks` / `VideoNamingContext`，已登记于根 `CONTRACT_CHANGES.md`。

### 1.5 单元测试（`core/src/jvmTest/kotlin/com/yunx/core/`）
- `download/DownloadCoreTest.kt`（12）：多分片 Range 下载+SHA-256、无 Range 回退单流、探测、Range 策略、路径策略、设置钳制、调试日志脱敏、文件夹分组、C1 多账号、DASH/仅音频/Live Photo/HLS 分流、粘贴链接、直写清单。
- `download/DownloadManagerTest.kt`（6）：直链任务完成、移除任务保留完成文件、DASH 合轨调用后处理器、仅音频抽轨、任务库恢复为暂停、非法入队拒绝。
- `mux/MuxAndMediaTest.kt`（7）：HLS master/media 解析、AES-128 解密、仅 HTTPS 拒绝、DASH 输出规划、Live Photo 合成/拒绝非 JPEG。
- `p2p/P2pTest.kt`（8）：磁力/ed2k 解析与 base32、种子单/多文件 infoHash、Tracker/TrackerList、百度分片 CRC/MD5、CDN/peer SSRF 过滤、默认设置。
- `gopeed/GopeedTest.kt`（4）：REST CRUD/peer/暂停继续删除、引擎宿主装配、内核计划解析/sha256/zip 安装/导入、坏 zip 拒绝。

## 2. 已知限制与后续事项（如实说明）
1. **百度 P2P 真实 peer 数据面**：协议层（分片校验、解密、AES-GCM 快照、SSRF 过滤、CDN 回退续传）已完整实现并通过单测；真实 POP peer 拉取以 `BaiduSliceSource` 端口注入，默认 `p2pSource=null` 时按设置自动走 CDN 候选，不会伪造 P2P 流量。
2. **Android Gopeed 内核**：内置 Range/HLS 引擎与 MediaMuxer 后处理可直接使用；Gopeed in-process AAR 适配未在本轮引入（Android 端磁力/ed2k 需后续接入 Gopeed AAR 或独立进程），`AndroidDownloadPlatform` 已预留 `GopeedEngine` 注入点位置（当前 DownloadManager 的 gopeed 参数为空）。
3. **Windows FfmpegMuxer** 依赖 AI-2 已提供/可下载的 ffmpeg（`FfplayManager.locateFfmpeg()`），未安装时 DASH 合轨会明确失败并保留轨道，不静默产出坏文件。
4. **Android Manifest / MainActivity 接入**：属 AI-3 唯一 owner 目录，本轮按分工只提交片段与 composable 入口，未直接改 Manifest/MainActivity。
