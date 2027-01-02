/*
 * YunX (云析) - Android shell, stream 1 runtime wiring.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.android.features.parse

import android.content.Context
import com.yunx.core.account.FileAccountStore
import com.yunx.core.history.FileBookmarkStore
import com.yunx.core.history.FileHistoryStore
import com.yunx.core.parse.YunXCoreClient
import java.io.File

/**
 * Android 端流 1 运行时：文件落在应用私有目录 `files/yunx/` 下，凭证/历史不写日志。
 * 后续流 3/4/5 可以复用这个 runtime，或通过 [YunXCoreClient] 注入各自实现。
 */
class YunXAndroidRuntime(context: Context) {
    private val dir: File = File(context.filesDir, "yunx").apply { mkdirs() }
    val accountStore = FileAccountStore(File(dir, "accounts.json"))
    val historyStore = FileHistoryStore(File(dir, "history.json"))
    val bookmarkStore = FileBookmarkStore(File(dir, "bookmarks.json"))
    val client = YunXCoreClient(accountStore, historyStore, bookmarkStore)
}
