// YunX-Unified (云析) · AGPL-3.0-or-later · AI-3 回归用例
// 目录导航 / 排序 / 缩略图开关 / 多选批量 / 名称校验 / 隐藏未登录与网盘排序联动。
package com.yunx.core.cloud

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CloudFileOpsTest {
    private val files = listOf(
        CloudFileEntry("d1", "相册", isDir = true, thumbnailUrl = "http://t/d1"),
        CloudFileEntry("f1", "b.mp4", size = 200, createdAt = 2, mime = "video/mp4", thumbnailUrl = "http://t/f1"),
        CloudFileEntry("f2", "A.txt", size = 100, createdAt = 3),
    )

    @Test fun `进入目录与路径回退且百度用 fidToken`() {
        var state = CloudBrowserState(CloudPlatform.QUARK, files = files)
        state = state.enter(files[0])
        assertEquals(listOf("相册"), state.path.map { it.name })
        assertEquals("d1", state.currentDirId)
        assertEquals(state, state.enter(files[1]).copy(path = state.path)) // 文件不可进入
        assertTrue(state.back().path.isEmpty())
        val baidu = CloudBrowserState(CloudPlatform.BAIDU, files = files).enter(CloudFileEntry("x", "dir", isDir = true, fidToken = "/a/b"))
        assertEquals("/a/b", baidu.currentDirId)
    }

    @Test fun `目录优先排序与名称大小时间排序`() {
        val s = CloudBrowserState(CloudPlatform.QUARK, files = files)
        assertEquals(listOf("相册", "A.txt", "b.mp4"), s.visibleFiles().map { it.name })
        assertEquals(listOf("A.txt", "b.mp4", "相册"), s.copy(sort = CloudSort.NAME).visibleFiles().map { it.name })
        assertEquals(listOf("b.mp4", "A.txt", "相册"), s.copy(sort = CloudSort.SIZE).visibleFiles().map { it.name })
        assertEquals(listOf("f2", "f1", "d1"), s.copy(sort = CloudSort.CREATED_AT).visibleFiles().map { it.fid })
    }

    @Test fun `缩略图开关按设置裁剪且不改文件名多行之外的字段`() {
        val on = CloudBrowserState(CloudPlatform.QUARK, files = files).visibleFiles()
        val off = CloudBrowserState(CloudPlatform.QUARK, files = files, prefs = CloudDisplayPrefs(thumbnails = false)).visibleFiles()
        assertEquals(2, on.count { it.thumbnailUrl != null })
        assertEquals(0, off.count { it.thumbnailUrl != null })
        assertEquals(on.map { it.fid }, off.map { it.fid })
    }

    @Test fun `多选批量动作校验含目录与自身目标`() {
        var s = CloudBrowserState(CloudPlatform.QUARK, path = listOf(CloudPathNode("root", "0")), files = files)
        assertFalse(s.checkBatch(BatchAction.MOVE).ok)
        s = s.toggle("f1").toggle("f2")
        assertEquals(2, s.selection.size)
        assertFalse(s.checkBatch(BatchAction.MOVE).ok) // 缺目标目录
        assertFalse(s.checkBatch(BatchAction.MOVE, "0").ok) // 目标=当前目录
        assertEquals("d9", s.checkBatch(BatchAction.MOVE, "d9").targetDirId)
        assertTrue(s.checkBatch(BatchAction.DELETE).ok)
        assertTrue(s.checkBatch(BatchAction.CREATE_SHARE).ok)
        assertTrue(s.checkBatch(BatchAction.DOWNLOAD_LINK).ok)
        assertFalse(s.toggle("d1").checkBatch(BatchAction.DOWNLOAD_LINK).ok) // 文件夹不能取直链
        assertFalse(CloudBrowserState(CloudPlatform.ILANZOU, selection = setOf("f1")).checkBatch(BatchAction.CREATE_SHARE).ok)
        // 蓝奏云支持移动，只是不支持分享转存（转存原因由 SharePolicy.saveGuard 给出）
        assertEquals("x", CloudBrowserState(CloudPlatform.LANZOU, selection = setOf("f1")).checkBatch(BatchAction.MOVE, "x").targetDirId)
    }

    @Test fun `名称校验与目录选择器防循环`() {
        assertEquals(null, CloudNames.validate("新文件夹"))
        assertTrue(CloudNames.validate("a/b")!!.contains("不能包含"))
        assertTrue(CloudNames.validate(" 空格")!!.contains("首尾"))
        assertTrue(CloudNames.validate(".")!!.contains("不合法"))
        assertEquals(1, CloudFolderPicker.directories(files).size)
        assertFalse(CloudFolderPicker.canPick("d1", setOf("d1")))
        assertTrue(CloudFolderPicker.canPick("d9", setOf("d1")))
        assertEquals("夸克网盘 / 相册", CloudFolderPicker.pathLabel(listOf(CloudPathNode("相册", "d1")), CloudPlatform.QUARK))
    }

    @Test fun `隐藏未登录与 driveOrder 联动不丢平台`() {
        val prefs = CloudDisplayPrefs(hideUnlogged = true, driveOrder = "baidu,quark,脏值,baidu")
        val logged = setOf(CloudPlatform.BAIDU, CloudPlatform.QUARK)
        assertEquals(listOf(CloudPlatform.BAIDU, CloudPlatform.QUARK), DriveListPolicy.visible(logged, prefs))
        val order = DriveOrder.parse(prefs.driveOrder)
        assertEquals(10, order.size)
        assertEquals(listOf(CloudPlatform.BAIDU, CloudPlatform.QUARK), order.take(2))
        assertEquals(10, DriveListPolicy.visible(emptySet(), CloudDisplayPrefs()).size)
        assertEquals("baidu,quark", DriveOrder.serialize(listOf(CloudPlatform.BAIDU, CloudPlatform.QUARK)))
    }

    @Test fun `设置读取端口默认值与键名冻结`() {
        val p = CloudDisplayPrefs.read(DefaultCloudSettings)
        assertTrue(p.thumbnails)
        assertFalse(p.multiLineName)
        assertEquals("cloudThumbnails", CloudSettingKeys.CLOUD_THUMBNAILS)
        assertEquals("hideUnloggedDrives", CloudSettingKeys.HIDE_UNLOGGED_DRIVES)
    }
}
