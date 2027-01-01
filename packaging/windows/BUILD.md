# Windows 构建与打包（AI-2）

工具链按《YunX-Unified分工说明》锁死：**Kotlin 2.1.0 / Gradle 9.0.0 Wrapper / JDK 17 / Compose Desktop 1.7.3 / JCEF 132**。
不引入 Flutter/Electron/Tauri/Python 运行时；不自行加 Gradle 插件。

## 1. 合并前置（MainAgent）

1. 以 `packaging/windows/windowsApp.build.gradle.kts` 为底定稿 `windowsApp/build.gradle.kts`
   （叠加 AI-1/3/4/5 依赖；`:core` 需暴露 jvmAndAndroidMain 给 windowsApp）。
2. 提供 `windowsApp` 主类 `com.yunx.desktop.MainKt`（Main.kt），启动早期按 CHANGES.md §3.2 顺序绑定。
3. 仓库根 `version.txt`（第一行版本号；第二行 Beta=1/0）、Gradle Wrapper（9.0.0）、`gradle/wrapper/gradle-wrapper.jar`。
4. 绑定接缝：SettingsStore / DiagnosticLog / DiagnosticNetworkInterceptor / Token 加密器（旧数据兼容务必改绑 FileCredentialCipher）。

## 2. 开发运行

```powershell
# Windows，JDK 17（脚本会自动定位/下载便携 JDK）
.\gradlew.bat :windowsApp:run
```

- `compileDarkMode` 自动用 MSVC（vcvars64）或 MinGW 编 `packaging/windows/native/darkmode.cpp` → `build/native/darkmode.dll`，
  并并入 `java.library.path`。
- JCEF 原生库开发期由 jcefmaven 从 classpath 自解（首次约 260MB，落缓存目录 `jcef-bundle`）。
- 遮罩选位器：先按 §3 编 `build\YunX-PositionPicker.exe`，`processResources` 会把它打进 jar 的 `yunx/` 前缀。

## 3. 便携版（免安装）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File packaging\windows\portable-package.ps1
```

流程（脚本内 [1/5]~[5b/5]）：
1. csc 编 picker → Gradle `:windowsApp:jar :windowsApp:compileDarkMode :windowsApp:exportRuntimeLibs :windowsApp:exportJcefNatives`；
2. 组装 portable-libs + 依赖裁剪（图标按引用裁剪 / sqlite 只留 Windows 原生 / skiko jar 移除但原生 DLL 随包）；
3. `JcefNativesPacker` 把 CEF 原生包重打成 `jcef-natives.tar.gz`（语言包裁到 zh-CN）；
4. jlink 运行时镜像（含 java.sql/jdk.httpserver/jdk.unsupported.desktop/jdk.accessibility 等显式模块）+ jpackage app-image；
5. csc 编自研启动器（进程内 JVM，宽字符 API，中文路径/重命名安全）覆盖 exe；解 skiko 原生 + darkmode.dll 到 app\；
6. 写 `portable.marker`（数据/偏好随目录走）。

输出：`release\YunX-Desktop\`（整文件夹可拷贝，双击 `YunX-Desktop.exe`）。

## 4. 安装版

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File packaging\windows\installer-package.ps1
```

先复用便携版产物，再用 Inno Setup 6（缺失自动下载静默安装）压成单文件安装包：
`release\YunX-Desktop-setup-<版本>.exe`。中文向导（installer\ChineseSimplified.isl 随仓库分发）、
每用户安装（%LOCALAPPDATA%\Programs，无 UAC）、开始菜单/桌面快捷方式带 **AUMID YunX.Desktop**（Toast 必需）、可卸载。
安装包排除 `portable.marker` 与 `data\*`。

## 5. 命名与兼容决策

产物沿用 **YunX-Desktop** 命名（exe/cfg/ico/AUMID/数据目录 `.yunx-desktop`）：
- Toast 依赖开始菜单快捷方式 AUMID 与旧版一致；
- 旧版数据目录/注册表 prefs 由 AI-5 StorageMigrator 迁移，目录名不变最稳；
- 品牌改名（如 YunX.exe）需联动 launcher cfg 名/iss/ps1/AUMID/迁移，留 MainAgent 统一决策。

## 6. 图标裁剪包

`windowsApp/libs/material-icons-extended-trimmed-1.7.3.jar` 按实际引用裁剪（参考版 92 图标口径）。
新增/删除图标后需重新生成：扫描产物 class 常量池收集 `androidx/compose/material/icons/**` 引用，
从官方 material-icons-extended-desktop-1.7.3.jar 只抽取被引用 class（portable-package.ps1 [2b/5] 有同逻辑可复用）。
**不要**改回完整 materialIconsExtended（36MB）。

## 7. 校验命令（口径）

```text
核心：  ./gradlew :core:jvmTest
Windows：./gradlew :windowsApp:run  /  portable-package.ps1  /  installer-package.ps1
```

AI-2 已在 Linux 完成：非 UI 全量编译冒烟（Kotlin 2.1.0 / -jvm-target 17）+ 37 项单测（见 output/AI-2/TEST_REPORT.md）。
UI/真机项在合并后的 Windows 环境验收。
