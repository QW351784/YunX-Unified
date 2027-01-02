// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 独占 androidApp/platform/android
// 相册/MediaStore 媒体集合保存：Android 10+ 分区存储，9- 回退公共目录；真实 MIME。
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 来源: references/YunX/.../data/download/DownloadSaver.kt (MediaStore 保存逻辑)
// references/yunx_flutter/lib/data/system/gallery_saver.dart
package com.yunx.android.platform.android

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

enum class MediaCollection { IMAGES, VIDEO, AUDIO, DOWNLOADS }

class MediaStoreSaver(private val context: Context) {
    fun collectionUri(collection: MediaCollection): Uri = when (collection) {
        MediaCollection.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        MediaCollection.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        MediaCollection.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        MediaCollection.DOWNLOADS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Files.getContentUri("external")
    }

    fun relativePath(collection: MediaCollection): String = when (collection) {
        MediaCollection.IMAGES -> Environment.DIRECTORY_PICTURES + "/YunX"
        MediaCollection.VIDEO -> Environment.DIRECTORY_MOVIES + "/YunX"
        MediaCollection.AUDIO -> Environment.DIRECTORY_MUSIC + "/YunX"
        MediaCollection.DOWNLOADS -> Environment.DIRECTORY_DOWNLOADS + "/YunX"
    }

    fun insert(collection: MediaCollection, name: String, mime: String, size: Long): Uri? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath(collection))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(relativePath(collection).substringBefore('/')), "YunX")
                dir.mkdirs()
                put(MediaStore.MediaColumns.DATA, File(dir, name).absolutePath)
            }
            if (size > 0) put(MediaStore.MediaColumns.SIZE, size)
        }
        context.contentResolver.insert(collectionUri(collection), values)
    }.getOrNull()

    fun markReady(uri: Uri): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(uri, values, null, null) > 0
        } else true
    }.getOrDefault(false)

    /** 按扩展名推断集合；与 core/cloud 的预览分类同一口径。 */
    fun collectionOf(name: String, mime: String?): MediaCollection = when {
        mime?.startsWith("image/") == true || name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp") -> MediaCollection.IMAGES
        mime?.startsWith("video/") == true || name.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "webm") -> MediaCollection.VIDEO
        mime?.startsWith("audio/") == true || name.substringAfterLast('.', "").lowercase() in setOf("mp3", "flac", "m4a") -> MediaCollection.AUDIO
        else -> MediaCollection.DOWNLOADS
    }
}
