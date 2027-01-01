# AI-4 测试与构建验证报告

## 1. 本地验证环境
- 环境：云主机 Linux（4GB 内存），JDK 17（`/home/user/tools/jdk17`），Android SDK 36。
- 命令：`./gradlew ... --offline --no-daemon -Dorg.gradle.jvmargs="-Xmx1536m ..."`。

## 2. 本地已通过项
| 验证项 | 命令 | 结果 |
|---|---|---|
| core 编译（JVM） | `:core:compileKotlinJvm` | 通过 |
| DownloadCoreTest（12 用例） | `:core:jvmTest --tests com.yunx.core.download.DownloadCoreTest` | 通过 |
| DownloadManagerTest（6 用例） | `:core:jvmTest --tests com.yunx.core.download.DownloadManagerTest` | 通过 |
| MuxAndMediaTest（7 用例） | `:core:jvmTest --tests com.yunx.core.mux.MuxAndMediaTest` | 通过 |
| P2pTest（8 用例） | `:core:jvmTest --tests com.yunx.core.p2p.P2pTest` | 通过 |
| GopeedTest（4 用例） | `:core:jvmTest --tests com.yunx.core.gopeed.GopeedTest` | 通过 |
| Windows 桌面端编译 | `:windowsApp:compileKotlin` | 通过 |
| Android 端编译 | `:androidApp:compileDebugKotlin` | 通过 |

> 说明：本地沙箱仅 4GB 内存，一次性跑全量 `:core:jvmTest` 时曾被外部资源限制中断，因此按测试类分别运行；全量汇总以 GitHub Actions CI 结果为准（见下节）。

## 3. GitHub Actions 验证
- 提交并推送 main 后由 workflow 执行 `:core:jvmTest`、`:windowsApp:test`、Windows App 编译/暗色导出、`:androidApp:assembleDebug`、Windows 便携版+安装包产物（workflow_dispatch）。
- CI 结果与产物链接在交付回复中同步。

## 4. 本轮修复的真实缺陷（测试驱动）
1. `MagnetLink` 的 btih 正则带了 `xt=` 前缀，但解析时已按 `=` 拆出 value，导致所有磁力链接解析失败 → 修正正则为 `(?:xt=)?urn:btih:...`。
2. `TrackerList.isValid` 对无显式端口的 `https://host/announce`（URI port=-1）误判非法 → 允许 port<=0。
3. 修复 `ChunkDownloader` 内联 lambda 中 `continue` 的 Kotlin 2.1 语法兼容问题（改为标志位）。
