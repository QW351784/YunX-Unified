// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// SAF 下载目录：保存 treeUri 持久化权限，回退应用外部私有目录，供 AI-4/AI-5 存储目录设置调用。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../util/StorageDirs.kt
// references/yunx_flutter/lib/data/system/permissions_client.dart
package com.yunx.android.platform.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

class StorageDirs(private val context: Context) {
    companion object { const val PREF = "yunx_storage"; const val KEY_TREE_URI = "download_tree_uri" }

    private val prefs get() = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun currentTreeUri(): Uri? = prefs.getString(KEY_TREE_URI, null)?.let(Uri::parse)

    /** 选择器返回后调用：持久化读+写权限，避免重启后失效。 */
    fun persist(treeUri: Uri): Boolean = runCatching {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(treeUri, flags)
        prefs.edit().putString(KEY_TREE_URI, treeUri.toString()).apply()
        true
    }.getOrDefault(false)

    fun clear() = prefs.edit().remove(KEY_TREE_URI).apply()

    fun downloadDir(): DocumentFile? {
        val tree = currentTreeUri()?.let { DocumentFile.fromTreeUri(context, it) }
        if (tree != null && tree.canWrite()) return tree
        return context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            ?.let { DocumentFile.fromFile(it) }
    }

    /** 储存目录三位置（下载/缓存/数据库）中「下载目录」的平台展示值。 */
    fun displayPath(): String = currentTreeUri()?.toString()
        ?: context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)?.absolutePath
        ?: ""
}
