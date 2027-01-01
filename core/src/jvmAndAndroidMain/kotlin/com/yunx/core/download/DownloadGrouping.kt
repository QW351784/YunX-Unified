/*
 * YunX (云析) - Unified shared core, download stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.download

import java.io.File

/**
 * 下载页「文件夹分组」键计算：同时看 **保存根目录** 与 **顶级文件夹名**，
 * 防止同一文件夹下载到不同位置时被误合并。
 */
object DownloadGrouping {

    fun folderSaveRoot(task: DownloadTask, globalSaveRoot: String?): String {
        val name = task.fileName.replace('\\', '/')
        if (task.savePath.isNotBlank() && name.contains('/')) {
            var dir = File(task.savePath).parentFile
            val segments = name.substringBeforeLast('/').split('/').filter { it.isNotBlank() }
            repeat(segments.size) { dir = dir?.parentFile }
            if (dir != null) return dir.absolutePath
        }
        return task.taskSaveDir.takeIf { it.isNotBlank() }
            ?: task.saveDir.takeIf { it.isNotBlank() }
            ?: globalSaveRoot.orEmpty()
    }

    fun groupKey(task: DownloadTask, globalSaveRoot: String?): Pair<String, String> {
        val root = normalizeRoot(folderSaveRoot(task, globalSaveRoot))
        val folder = task.fileName.replace('\\', '/').substringBefore('/')
        return root to folder
    }

    fun normalizeRoot(root: String): String {
        if (root.isBlank()) return ""
        val path = runCatching { File(root).absolutePath }.getOrDefault(root)
        val trimmed = path.trimEnd('\\', '/')
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        return if (isWindows) trimmed.lowercase() else trimmed
    }
}

/** 下载页列表的扁平化行（展开后子项作为独立 LazyColumn item，避免上千文件卡顿）。 */
sealed interface DownloadListRow {
    val key: String

    data class RootTask(val task: DownloadTask) : DownloadListRow {
        override val key: String get() = "root_${task.id}"
    }

    data class FolderHeader(
        val groupId: String,
        val folder: String,
        val saveRoot: String,
        val tasks: List<DownloadTask>,
        val expanded: Boolean,
    ) : DownloadListRow {
        override val key: String get() = "folder_$groupId"
        val downloaded: Long get() = tasks.sumOf { it.downloadedSize.coerceAtLeast(0) }
        val total: Long get() = tasks.sumOf { it.totalSize.coerceAtLeast(0) }
        val active: Boolean get() = tasks.any { it.isActive }
        val failed: Boolean get() = tasks.any { it.status == DownloadStatus.FAILED }
    }

    data class FolderChild(
        val groupId: String,
        val task: DownloadTask,
        val first: Boolean,
        val last: Boolean,
    ) : DownloadListRow {
        override val key: String get() = "child_${groupId}_${task.id}"
    }
}

/**
 * 下载页列表数据准备（纯函数，不依赖 Compose/Android/Desktop）。
 *
 * @param timeMix 为 true 时按创建时间混排（新的在前，根任务与文件夹组一起排序）；
 *                为 false 时根任务在前、文件夹组在后，失败项置顶。
 */
object DownloadListLayout {

    fun groupId(normalizedRoot: String, folder: String): String = "$normalizedRoot\u0000$folder"

    fun rows(
        tasks: List<DownloadTask>,
        globalSaveRoot: String?,
        collapsedGroupIds: Set<String> = emptySet(),
        timeMix: Boolean = false,
    ): List<DownloadListRow> {
        val rows = ArrayList<DownloadListRow>(tasks.size + 8)

        val rootTasks = tasks.filter { !it.fileName.contains('/') }
        val grouped = tasks.filter { it.fileName.contains('/') }
            .groupBy { DownloadGrouping.groupKey(it, globalSaveRoot) }

        fun rootOrder(list: List<DownloadTask>): List<DownloadTask> =
            if (timeMix) list.sortedByDescending { it.createdAt }
            else list.sortedBy { if (it.status == DownloadStatus.FAILED) 0 else 1 }

        fun groupOrder(list: Collection<Map.Entry<Pair<String, String>, List<DownloadTask>>>): List<Map.Entry<Pair<String, String>, List<DownloadTask>>> =
            if (timeMix) list.sortedByDescending { e -> e.value.maxOfOrNull { it.createdAt } ?: 0L }
            else list.sortedBy { e -> if (e.value.any { it.status == DownloadStatus.FAILED }) 0 else 1 }

        if (!timeMix) {
            rootOrder(rootTasks).forEach { rows += DownloadListRow.RootTask(it) }
            emitGroups(rows, groupOrder(grouped.entries), globalSaveRoot, collapsedGroupIds)
        } else {
            // 按时间混排：把根任务与文件夹组当作条目，统一按各自最新时间倒序
            val entries = ArrayList<Pair<Long, Any>>()
            rootTasks.forEach { entries += (it.createdAt) to it }
            grouped.forEach { (_, list) -> entries += (list.maxOfOrNull { it.createdAt } ?: 0L) to list }
            entries.sortedByDescending { it.first }.forEach { (_, item) ->
                when (item) {
                    is DownloadTask -> rows += DownloadListRow.RootTask(item)
                    is List<*> -> emitGroups(rows, listOf(groupEntry(item.filterIsInstance<DownloadTask>())), globalSaveRoot, collapsedGroupIds)
                }
            }
        }
        return rows
    }

    private fun groupEntry(list: List<DownloadTask>): Map.Entry<Pair<String, String>, List<DownloadTask>> =
        java.util.AbstractMap.SimpleImmutableEntry(DownloadGrouping.groupKey(list.first(), null), list)

    private fun emitGroups(
        rows: MutableList<DownloadListRow>,
        entries: List<Map.Entry<Pair<String, String>, List<DownloadTask>>>,
        globalSaveRoot: String?,
        collapsed: Set<String>,
    ) {
        entries.forEach { entry ->
            val (root, folder) = entry.key
            val gid = groupId(root, folder)
            val groupTasks = entry.value
            val expanded = gid !in collapsed
            rows += DownloadListRow.FolderHeader(
                groupId = gid,
                folder = folder,
                saveRoot = DownloadGrouping.folderSaveRoot(groupTasks.first(), globalSaveRoot),
                tasks = groupTasks,
                expanded = expanded,
            )
            if (expanded) {
                val ordered = groupTasks.sortedBy { if (it.status == DownloadStatus.FAILED) 0 else 1 }
                ordered.forEachIndexed { index, task ->
                    rows += DownloadListRow.FolderChild(
                        groupId = gid,
                        task = task,
                        first = index == 0,
                        last = index == ordered.lastIndex,
                    )
                }
            }
        }
    }
}
