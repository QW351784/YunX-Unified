# YunX-Unified

云析三端（Android 原版 / Flutter 版 / Windows 桌面版）融合后的统一工程。许可证：**AGPL-3.0-or-later**，保留上游版权头。

> 仓库：<https://github.com/QW351784/YunX-Unified>（分支 `main`）。当前已合入：AI-1 解析/账号核心 + **AI-2 桌面端能力 + GitHub + 浏览器插件（第二份工作）**。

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
├─ windowsApp/              Compose Desktop 壳（Main.kt 主窗口壳 + AI-2 platform/features）
├─ browser-extension/       Windows 附属 MV3 扩展（仅 AI-2，已合入完整实现）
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

## 当前状态（截至 2026-12-31 · AI-1 + AI-2 已合入）

- **AI-1（网盘/视频解析、口令、账号、`.yunx` 备份、历史/收藏、命名/嗅探）**：`core/src/jvmAndAndroidMain` + `commonMain/api/DirectDownload.kt`。
- **AI-2（第二份工作：Windows 桌面端能力 + GitHub 全链路 + 浏览器插件）**：
  - `core/.../github/`：仓库/文件/Release/raw 解析、树/README/Release API、Device Flow + PAT、私有仓库只读、Token 加密存储、5 镜像测速、运行时注入；
  - `windowsApp/platform/`：托盘 + Win32 原生菜单 + darkmode.dll、单实例、窗口动效、渲染后端、遮罩选位、IFileDialog 原生对话框、explorer 定位、剪贴板、Toast/保活、系统代理、Gopeed 进程宿主、DPAPI Token 加密、设置桥/日志门面；
  - `windowsApp/features/{desktop,github}/`：JCEF 132 登录基建 + 浏览器 Cookie 导入、ffplay/JavaFX/FFmpeg 引擎/AcFun HLS/B 站单文件预览、浏览器插件桥 + 接管弹窗、剪贴板分享弹窗、GitHub 登录对话框与 README 图片镜像转换；
  - `windowsApp/Main.kt`：主窗口壳装配（启动顺序、托盘、关闭行为、启动位置/遮罩选位、淡入淡出、剪贴板与接管弹窗、桌面能力面板）；
  - `browser-extension/` MV3 插件、`packaging/windows/` 便携版/安装版脚本、`launcher/`、`picker/`、`installer/`。
- **验证**：`./gradlew :core:jvmTest :windowsApp:test` 57 项单测全绿（core 37 + desktop 20）；`:androidApp:assembleDebug` 与 Windows 平台构建由 `.github/workflows/ci.yml` 在 GitHub Actions 上验证。
- `androidApp` 仍为占位壳（AI-3/4/5 尚未合入）；`windowsApp` 主窗口壳当前展示 AI-2 桌面能力面板，其他业务页合并后接入导航。

## 分工与目录归属（必须遵守）

以 `docs/YunX-Unified分工说明.md` 为唯一口径：
- 仅 Android 手机端 + Windows 桌面端（含 Windows 附属 browser-extension），Flutter 只作参考；
- 每项只改自己独占目录；**`AndroidManifest.xml` 与 Android 平台宿主只归 AI-3**，**`windowsApp/platform/**`、JCEF、打包、GitHub、插件只归 AI-2**；
- 跨目录需要接口/Manifest 条目时，在自己的 `CHANGES.md` 交付片段，由对应 owner 合并，禁止直接修改。
