# AI-2 测试报告

环境：Linux x64 / OpenJDK 21（编译目标 **-jvm-target 17**，与口径 JDK 17 工具链一致）/ Kotlin 2.1.0（Maven 官方编译器）
依赖版本与口径一致：OkHttp 4.12.0、kotlinx-coroutines 1.9.0、org.json 20240303、JNA 5.15.0（构建提案锁 5.14.0，API 兼容已验证）、JUnit 4.13.2、MockWebServer 4.12.0。

## 1. 编译冒烟（通过）

命令（等效 `compile-smoke.sh`）：

```bash
java -cp kotlin-compiler-2.1.0.jar:... org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -jvm-target 17 -d build-smoke \
  <core/api 冻结契约副本> \
  core/src/jvmAndAndroidMain/kotlin/com/yunx/core/github/*.kt \
  windowsApp/.../platform/**（全部非 UI） \
  windowsApp/.../features/desktop/{bridge,login 非 JCEF,preview 非 Compose,clipboard 识别器}
```

结果：**0 错误**。覆盖 40 个 Kotlin 文件（GitHub 核心 10、平台层 21、桥/登录规则/预览逻辑/识别器 9）。
说明：core/api 契约副本仅用于本冒烟，正式文件由 MainAgent 维护，不随交付。

## 2. 单元测试（37 项全部通过）

命令：

```bash
# 测试编译（-Xfriend-paths=build-smoke 等效 Gradle test 对 main 的 internal 可见性）
kotlinc -jvm-target 17 -Xfriend-paths=build-smoke -cp build-smoke:<deps> -d build-test \
  core/src/jvmTest/kotlin/com/yunx/core/github/*.kt \
  windowsApp/src/test/kotlin/**/*.kt
# 运行
java -cp build-test:build-smoke:<deps> org.junit.runner.JUnitCore \
  com.yunx.core.github.GitHubLinkParserTest \
  com.yunx.core.github.GitHubTokenStoreTest \
  com.yunx.core.github.GitHubPrivateAccessTest \
  com.yunx.core.github.GitHubDeviceAuthTest \
  com.yunx.desktop.features.desktop.login.MergeCookiesByNameTest \
  com.yunx.desktop.features.desktop.login.BaiduCookieRulesTest \
  com.yunx.desktop.features.desktop.preview.PreviewHlsRequestPolicyTest \
  com.yunx.desktop.features.desktop.clipboard.ClipboardShareRecognitionTest \
  com.yunx.desktop.platform.proc.GopeedProcessHostTest
```

结果：`OK (37 tests)`，耗时 21.6s（含 Device Flow slow_down 真实等待 ≥5s）。

| 测试类 | 项数 | 来源 | 覆盖点 |
|---|---|---|---|
| GitHubDeviceAuthTest | 2 | 上游移植 | Device Flow 无 scope、pending/slow_down 退避、拒绝时不泄露 device_code |
| GitHubPrivateAccessTest | 3 | 上游移植 | 私有仓库仅 api.github.com GET/HEAD 带凭证；下载拦截器不附加凭证到非 GitHub |
| GitHubLinkParserTest | 7 | 新增 | raw/release 直链、仓库子路径、账号、功能页排除、非 GitHub 文本 |
| GitHubTokenStoreTest | 4 | 新增 | 加密往返、未绑定加密器拒写（绝不明文落盘）、解不开不删密文（#179）、清除 |
| MergeCookiesByNameTest | 4 | 上游移植 | 同名 Cookie 去重保序（百度 errno=-6，#94） |
| BaiduCookieRulesTest | 4 | 新增 | 清洗稳定/去重/排序、Cookie: 整行、Pan 域 STOKEN 优先、BDUSS+STOKEN 完整态 |
| PreviewHlsRequestPolicyTest | 5 | 上游移植 | 跨域剥离凭证头、HTTPS-only、相对解析 |
| ClipboardShareRecognitionTest | 8 | 新增 | 夸克/百度/蓝奏/优享/123/115/GitHub 识别、非分享不误报 |
| GopeedProcessHostTest | 2 | 新增 | 启动参数仅回环+端口+存储目录、安装态同步 |

## 3. 静态审计（通过）

- 全部交付 Kotlin 文件的 `import com.yunx.*` 逐条比对声明存在性：**无悬空引用**。
- 全包扫描 `com.yunx.app`（旧包名）残留：**0**（含 .cs/.ps1）。
- 浏览器插件 ↔ 桥协议核对：端口区间 37021-37030、/ping 取 token、/hook 带 X-YunX-Token、CORS 仅扩展来源 —— 一致。
- 目录归属自查：全部文件落在补充口径 §4.1 AI-2 owner 目录（core/**/github/**、windowsApp/platform/**、
  windowsApp/features/{desktop,github}/**、browser-extension/**、packaging/windows/**、launcher/**、picker/**、installer/**）；
  **androidApp/ 零改动**。

## 4. 未在本环境验证（需 MainAgent 统一构建/Windows 真机）

1. Compose/JCEF/JavaFX UI 文件编译（15 个文件，清单见 CHANGES.md §4.1）——本环境无 Compose Desktop/JCEF 完整依赖。
2. `:windowsApp:run`、安装版/便携版打包（jlink/jpackage/Inno Setup/csc/MSVC）——需 Windows + JDK 17 + VS Build Tools。
3. DPAPI 加解密、Toast 送达、IFileDialog、系统代理注册表、darkmode.dll、JCEF 登录、ffplay 嵌入播放 —— Windows 真机冒烟。
4. GitHub 真实网络链路（公开/私有/镜像测速/README）——冒烟用例已用 MockWebServer/拦截器覆盖协议层。

## 5. 合并后建议验收清单（AI-2 范围）

- [ ] `./gradlew :core:jvmTest`（含本包 4 个 GitHub 测试类）
- [ ] `./gradlew :windowsApp:run`：托盘菜单/深色、关闭行为、位置 picker、剪贴板弹窗、接管弹窗
- [ ] JCEF 登录（任一网盘）+ 本机浏览器 Cookie 导入 + Cookie 清除
- [ ] ffplay 边下边播 / JavaFX 兜底 / 引擎下载·卸载 / AcFun HLS 预览 / B 站单文件兜底
- [ ] Toast 完成通知（AUMID 兜底）、阻止休眠
- [ ] 插件嗅探→接管→归还+5 分钟冷却全链路
- [ ] GitHub：公开仓库树/README、Device Flow、PAT、私有只读、镜像 auto/fixed/custom
- [ ] Gopeed：AI-4 REST 连宿主端口、导入前 stop、残留进程清理
- [ ] 便携版（portable.marker，数据随目录）与安装版（AUMID/卸载）构建产出

---

## 6. 合并后统一构建验证（MainAgent，2026-12-31，GitHub Actions）

仓库：<https://github.com/QW351784/YunX-Unified>（`main`），工作流 `.github/workflows/ci.yml`。
环境（与口径一致）：JDK 17（Temurin）、Gradle 9.0.0 Wrapper、Kotlin 2.1.0、Android SDK platform 36 + build-tools 36、`YUNX_USE_MIRROR=false`。

### 6.1 Linux：`:core:jvmTest` + `:windowsApp:test`

命令：`./gradlew :core:jvmTest :windowsApp:test --console=plain`

结果：**BUILD SUCCESSFUL，57 项单测全部通过（0 失败 0 错误）**

| 测试类 | 项数 | 归属 |
|---|---|---|
| AuthBackupTest | 5 | AI-1 |
| LinkAndParseTest | 8 | AI-1 |
| AccountAndHistoryTest | 4 | AI-1 |
| NamingServiceTest | 3 | AI-1 |
| GitHubDeviceAuthTest | 4 | AI-2 |
| GitHubLinkParserTest | 7 | AI-2 |
| GitHubPrivateAccessTest | 2 | AI-2 |
| GitHubTokenStoreTest | 4 | AI-2 |
| ClipboardShareRecognitionTest | 8 | AI-2 |
| BaiduCookieRulesTest | 4 | AI-2 |
| MergeCookiesByNameTest | 4 | AI-2 |
| PreviewHlsRequestPolicyTest | 2 | AI-2 |
| GopeedProcessHostTest | 2 | AI-2 |

> AI-2 范围 37 项（core/github 17 + desktop 20）全绿；本机与 CI 结果一致。

### 6.2 Windows：`:windowsApp:test :windowsApp:jar :windowsApp:compileDarkMode :windowsApp:exportRuntimeLibs`

结果：**BUILD SUCCESSFUL**，产出：
- `windowsApp/build/libs/windowsApp.jar`
- `windowsApp/build/native/darkmode.dll`（MSVC `cl` 实编，PE32+ x86-64 DLL，非占位）
- `windowsApp/build/exportLibs/`（运行时依赖 jar）
- 单测在 Windows 上同样全绿。

### 6.3 Android：`:androidApp:assembleDebug`

结果：**BUILD SUCCESSFUL**，产出 `androidApp/build/outputs/apk/debug/androidApp-debug.apk`（约 13.4 MB）。
AI-2 对 `androidApp/` 零改动；APK 仅用于验证 KMP 共享核心（含 `core/github`、`core/api/Diagnostics.kt`）在 Android 侧可编译打包。

### 6.4 Windows 打包（便携版 + 安装版）

工作流 `windows-package` 作业执行：
- `packaging\windows\portable-package.ps1`（picker csc、Gradle 导出、CEF 原生包重打、jlink/jpackage、自研启动器、portable.marker）
- `packaging\windows\installer-package.ps1`（Inno Setup 6，中文向导，AUMID `YunX.Desktop`）

产物：`release/YunX-Desktop/`（免安装目录）与 `release/YunX-Desktop-setup-2.0.0.exe`（单文件安装包），作为 `yunx-unified-windows-release` 工件上传。

### 6.5 仍受运行环境限制的验证项（诚实清单）

- Windows 真机交互冒烟（托盘菜单视觉/暗色、Toast 送达、IFileDialog 模态、JCEF 登录实际加载、ffplay 嵌入播放、DPAPI 实际加解密）需在 Windows 桌面会话中人工验收，CI 无交互桌面。
- 旧三端数据迁移（`.yunx-desktop` / 注册表 prefs / `yunx.db`）与 AI-5 设置 schema 尚待 AI-5 合入后联调（接缝已预留，见 CHANGES.md §5）。
