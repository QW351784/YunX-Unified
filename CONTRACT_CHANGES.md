# CONTRACT_CHANGES（YunX-Unified 公共契约变更登记）

规则：`core/src/commonMain/kotlin/com/yunx/core/api/` 为冻结契约；任何 AI 需扩展时追加一条记录（原签名 → 新签名 → 影响项），并在交付说明标注。

## 2026-12-31 · AI-1 · `DirectDownloadLink` 增加可选 `metadata`

- **原签名**：

```kotlin
data class DirectDownloadLink(
    val url: String,
    val fallbackUrls: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    val fileName: String,
    val sizeBytes: Long = -1,
    val mime: String? = null,
    val platform: String,
    val sourceKind: String,
    val previewUrl: String? = null,
)
```

- **新签名**：在末尾增加 `val metadata: Map<String, String> = emptyMap()`。
- **原因**：解析层需要把下载层所需的附加信息透传下去（夸克/UC 临时转存目录 `cleanupDirFid`、HLS 标记、视频 DASH 音轨 `video.audioUrl`、Live Photo 动图 `video.motionUrl`、清晰度/标题/作者等），避免每加一个能力就改一次主契约。
- **兼容性**：带默认值，源兼容/二进制兼容；AI-4 下载层可不读，不认识的 key 必须忽略；敏感 Cookie 仍只放 `headers`，不进 `metadata`/日志/历史。
- **影响项**：AI-4（消费方，按需读取）、AI-3（云盘直链可选写入）、AI-5（无需处理）。
- **当前状态**：AI-1 已在 `parse/ShareResolutionService.kt`、`parse/VideoParseService.kt` 使用；AI-4 合并时按可选字段处理。

## 2026-12-31 · MainAgent · 补全冻结契约文件 `core/api/Diagnostics.kt`

- **变更**：按《公共接口契约与工程结构》§1.3 已冻结的 v0.1 定义，落地 `core/src/commonMain/kotlin/com/yunx/core/api/Diagnostics.kt`（`enum class DiagModule` 六模块 + `interface DiagnosticLog { log(...); event(...) }`）。签名与契约文档逐字一致，**无签名变化**。
- **原因**：AI-5 尚未合入，AI-2 的桌面日志门面（`PlatformLog` / `DesktopPlatformBindings`）引用了该契约类型；由 MainAgent 按冻结定义补齐，保证 `:windowsApp` 可编译。
- **影响项**：AI-5 实现 `DiagnosticLog` 时直接实现该接口即可；其他项无需改动。

## 2027-01-02 · AI-4 · 补全冻结契约文件 `core/api/DownloadRequest.kt`

- **原签名**：无独立文件（冻结契约 §1.3 已定义 `DownloadRequest` / `DashTracks` / `VideoNamingContext`，基线工程尚未落地）。
- **新签名**：新增 `DashTracks`、`VideoNamingContext`、`DownloadRequest`（字段与契约文档 §1.3 逐项一致：`links`、`platform`、`fileNameOverride`、`audioOnly`、`dashTracks`、`motionUrl`、`detailedNamingContext`、`saveDir`）；`DashTracks` 增加可选默认参数 `videoFileName` / `audioFileName` / `quality`。
- **原因**：AI-4 下载管线（直链/DASH/Live Photo/仅音频）与 AI-1 解析层之间的唯一 DTO；基线缺该文件导致下载模块无法独立编译。
- **兼容性**：全部新增字段带默认值，源兼容。
- **影响项**：AI-1 组装 `DownloadRequest` 时可直接传 `quality` 等新可选字段；AI-5 无需处理；AI-3 无需处理。
