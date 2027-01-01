// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：JCEF 登录服务门面 —— 供 AI-1 的 windowsApp/features/login 登录页调用。
// 分工边界：AI-2 提供登录容器/Cookie 读取清除/原生库安装/本机浏览器导入；
//           各平台的登录 URL、必需 Cookie 键、账号保存逻辑归 AI-1。
package com.yunx.desktop.features.desktop.login

import androidx.compose.runtime.Composable

/**
 * 桌面登录基建统一入口（冻结给 AI-1 的接口）。
 *
 * 用法（AI-1 登录页）：
 * 1. 应用启动时调 [warmUp]（后台安装 JCEF 原生库并初始化，不阻塞 UI）；
 * 2. 登录页里判断 [isAvailable]：可用 → 嵌入 [LoginContainer]；不可用 → 走手动粘贴兜底；
 * 3. 需要清登录态时调 [clearCookies]；需要本机浏览器一键导入时用 [discoverBrowsers]/[importCookies]。
 *
 * Cookie 字符串只交给 AI-1 的 onSave 落库（加密归 AI-1/AI-5），本服务不落盘、不写日志。
 */
object JcefLoginService {

    /** 后台预热：安装原生库 + 初始化 JCEF（幂等，可多次调用） */
    fun warmUp() {
        JcefHolder.initInBackground()
    }

    /** JCEF 是否已就绪（未就绪时登录页应显示手动粘贴兜底） */
    fun isAvailable(): Boolean = JcefHolder.isAvailable()

    /** 退出应用前静默释放（主窗口关闭流程调用） */
    fun shutdown() {
        JcefHolder.disposeQuietly()
    }

    /**
     * 内嵌浏览器登录容器。
     *
     * @param loginUrl 平台登录页地址（AI-1 提供）
     * @param domains 登录态 Cookie 域（如 pan.baidu.com）
     * @param requiredKeys 必须全部命中的 Cookie 键
     * @param anyOfKeys 任一命中即可的候选键（双形态平台兜底）
     * @param platform 平台标识（大写，如 BAIDU；百度走分步 Cookie 稳定性策略）
     * @param onSave AI-1 的保存回调（返回是否保存成功）
     */
    @Composable
    fun LoginContainer(
        loginUrl: String,
        domains: List<String>,
        requiredKeys: List<String>,
        platform: String,
        onSave: suspend (String) -> Boolean,
        onBack: () -> Unit,
        onSaved: () -> Unit,
        onSwitchToPaste: () -> Unit,
        anyOfKeys: List<String> = emptyList()
    ) {
        JcefLoginPane(
            loginUrl = loginUrl,
            domains = domains,
            requiredKeys = requiredKeys,
            platform = platform,
            onSave = onSave,
            onBack = onBack,
            onSaved = onSaved,
            onSwitchToPaste = onSwitchToPaste,
            anyOfKeys = anyOfKeys
        )
    }

    /** 清除指定域的 JCEF Cookie（切换账号/退出登录时用；异步等待完成） */
    suspend fun clearCookies(domains: List<String>) {
        CookieCleaner.clearCookiesAndWait(domains)
    }

    /** 发现本机可导入 Cookie 的浏览器（Chrome/Edge/Firefox/360/QQ） */
    fun discoverBrowsers(): List<BrowserCookieImporter.BrowserInfo> = BrowserCookieImporter.discoverBrowsers()

    /** 平台对应的 Cookie 域后缀 */
    fun domainSuffixes(platform: String): List<String> = BrowserCookieImporter.domainSuffixes(platform)

    /** 从指定浏览器导入平台 Cookie（DPAPI 解密；结果只回传调用方，不落盘） */
    fun importCookies(
        browser: BrowserCookieImporter.BrowserInfo,
        domains: List<String>
    ): BrowserCookieImporter.FoundCookies? = BrowserCookieImporter.importFrom(browser, domains)
}
