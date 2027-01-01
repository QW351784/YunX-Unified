// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-2 新增：GitHub 链接解析单测（仓库/账号/直链/特殊路径/非 GitHub）。
package com.yunx.core.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubLinkParserTest {

    @Test
    fun rawLinkIsDirectFile() {
        val r = GitHubLinkParser.parse("https://raw.githubusercontent.com/CYQawa/YunX/main/README.md")
        assertTrue(r is GitHubLinkType.DirectFile)
        assertEquals("README.md", (r as GitHubLinkType.DirectFile).fileName)
    }

    @Test
    fun releaseDownloadIsDirectFile() {
        val r = GitHubLinkParser.parse("https://github.com/CYQawa/YunX/releases/download/v1.3.1/app.apk")
        assertTrue(r is GitHubLinkType.DirectFile)
        assertEquals("app.apk", (r as GitHubLinkType.DirectFile).fileName)
    }

    @Test
    fun repoLinkWithSubPath() {
        val r = GitHubLinkParser.parse("https://github.com/CYQawa/YunX/tree/main/app/src")
        assertTrue(r is GitHubLinkType.Repository)
        r as GitHubLinkType.Repository
        assertEquals("CYQawa", r.owner)
        assertEquals("YunX", r.repo)
        assertEquals("tree/main/app/src", r.subPath)
    }

    @Test
    fun bareRepoLink() {
        val r = GitHubLinkParser.parse("看看这个 https://github.com/CYQawa/YunX 不错")
        assertTrue(r is GitHubLinkType.Repository)
        assertEquals("YunX", (r as GitHubLinkType.Repository).repo)
    }

    @Test
    fun accountLink() {
        val r = GitHubLinkParser.parse("https://github.com/CYQawa")
        assertTrue(r is GitHubLinkType.Account)
        assertEquals("CYQawa", (r as GitHubLinkType.Account).owner)
    }

    @Test
    fun specialPathsAreNotAccounts() {
        assertNull(GitHubLinkParser.parse("https://github.com/features"))
        assertNull(GitHubLinkParser.parse("https://github.com/login"))
    }

    @Test
    fun nonGithubTextReturnsNull() {
        assertNull(GitHubLinkParser.parse("https://pan.baidu.com/s/1abcdef"))
        assertNull(GitHubLinkParser.parse("普通文本没有链接"))
    }
}
