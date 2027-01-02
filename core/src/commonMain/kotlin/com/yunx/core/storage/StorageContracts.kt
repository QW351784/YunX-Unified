// YunX-Unified (云析) · AGPL-3.0-or-later
// YunX-Unified (云析) — 平台能力抽象（commonMain 不依赖 Android / AWT / Compose）
// Copyright (C) 2026 CYQawa, tidain, YunX contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// 来源: references/YunX-Desktop/.../AppContext.kt, references/yunx_flutter/lib/data/db/ *
package com.yunx.core.storage

/** 键值持久化：Android 用 SharedPreferences / Room settings 表，Windows 用 java.util.prefs / .properties。 */
interface KeyValueStorage {
    fun read(key: String): String?
    fun write(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
    fun snapshot(): Map<String, String>
}

/** 内存实现：测试 fixture 与「读取失败不阻断启动」的兜底。 */
class InMemoryKeyValueStorage(initial: Map<String, String> = emptyMap()) : KeyValueStorage {
    private val map = LinkedHashMap<String, String>(initial)
    override fun read(key: String): String? = map[key]
    override fun write(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    override fun keys(): Set<String> = map.keys.toSet()
    override fun snapshot(): Map<String, String> = LinkedHashMap(map)
}

interface Clock { fun nowMillis(): Long }
class MutableClock(private var now: Long = 1_700_000_000_000L) : Clock {
    override fun nowMillis(): Long = now
    fun advance(millis: Long) { now += millis }
    fun set(millis: Long) { now = millis }
}

/** 目录项快照（路径为绝对路径字符串，跨平台用 '/' 拼接）。 */
data class FileEntry(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val lastModified: Long,
)

/**
 * 文件访问抽象。诊断轮转、储存目录搬迁、旧三端迁移、资源合并校验共用一套口径，
 * JVM 侧用 java.io.File 实现，Android 侧用 File + SAF/MediaStore 实现。
 */
interface FileAccess {
    fun exists(path: String): Boolean
    fun isDirectory(path: String): Boolean
    fun isFile(path: String): Boolean
    fun mkdirs(path: String): Boolean
    fun readText(path: String): String?
    fun readBytes(path: String): ByteArray?
    fun writeText(path: String, text: String)
    fun appendText(path: String, text: String)
    fun copy(from: String, to: String): Boolean
    fun move(from: String, to: String): Boolean
    fun delete(path: String): Boolean
    fun size(path: String): Long
    fun lastModified(path: String): Long
    fun list(path: String): List<FileEntry>
    /** 递归快照（用于搬迁前的「先快照再拷贝」，避免目标在源内部时自我递归）。 */
    fun walk(path: String): List<FileEntry> {
        val out = mutableListOf<FileEntry>()
        fun visit(dir: String) {
            list(dir).forEach { entry ->
                out.add(entry)
                if (entry.isDirectory) visit(entry.path)
            }
        }
        visit(path)
        return out
    }
}

/** 纯内存文件树：单测用，支持 append / 轮转 / 搬迁 / 导出断言。 */
class InMemoryFileAccess(files: Map<String, String> = emptyMap(), private val clock: Clock = MutableClock()) : FileAccess {
    private data class Node(var text: String = "", var dir: Boolean = false, var modified: Long = 0L)
    private val nodes = LinkedHashMap<String, Node>()
    init {
        files.forEach { (path, text) ->
            parents(path).forEach { nodes[it] = Node(dir = true) }
            nodes[norm(path)] = Node(text = text, modified = clock.nowMillis())
        }
    }
    private fun norm(path: String) = path.trimEnd('/').ifEmpty { "/" }
    private fun parents(path: String): List<String> {
        val parts = norm(path).split('/').filter { it.isNotEmpty() }
        return (1 until parts.size).map { "/" + parts.take(it).joinToString("/") }
    }
    private fun node(path: String) = nodes[norm(path)]
    override fun exists(path: String) = node(path) != null
    override fun isDirectory(path: String) = node(path)?.dir == true
    override fun isFile(path: String) = node(path)?.let { !it.dir } == true
    override fun mkdirs(path: String): Boolean {
        parents(path).forEach { nodes.putIfAbsent(it, Node(dir = true)) }
        val n = nodes.getOrPut(norm(path)) { Node(dir = true, modified = clock.nowMillis()) }
        n.dir = true
        return true
    }
    override fun readText(path: String) = node(path)?.takeIf { !it.dir }?.text
    override fun readBytes(path: String) = readText(path)?.encodeToByteArray()
    override fun writeText(path: String, text: String) {
        parents(path).forEach { nodes.putIfAbsent(it, Node(dir = true)) }
        nodes[norm(path)] = Node(text = text, modified = clock.nowMillis())
    }
    override fun appendText(path: String, text: String) {
        val old = readText(path).orEmpty()
        writeText(path, old + text)
    }
    override fun copy(from: String, to: String): Boolean {
        val src = node(from) ?: return false
        if (src.dir) return false
        writeText(to, src.text)
        return true
    }
    override fun move(from: String, to: String): Boolean {
        val src = node(from) ?: return false
        if (src.dir) return false
        writeText(to, src.text)
        nodes.remove(norm(from))
        return true
    }
    override fun delete(path: String): Boolean = nodes.remove(norm(path)) != null
    override fun size(path: String) = readText(path)?.encodeToByteArray()?.size?.toLong() ?: 0L
    override fun lastModified(path: String) = node(path)?.modified ?: 0L
    override fun list(path: String): List<FileEntry> {
        val prefix = norm(path).trimEnd('/') + "/"
        return nodes.filterKeys { it.startsWith(prefix) && it != norm(path) && !it.substring(prefix.length).contains('/') }
            .map { (p, n) -> FileEntry(p, p.substringAfterLast('/'), if (n.dir) 0 else n.text.encodeToByteArray().size.toLong(), n.dir, n.modified) }
            .sortedBy { it.path }
    }
    /** 测试辅助：把所有文件路径与内容导出为 map。 */
    fun dump(): Map<String, String> = nodes.filterValues { !it.dir }.mapKeys { it.key }.mapValues { it.value.text }
}

/** 网络请求最小抽象：公告 / 支持开发者 / 更新说明共用；实现由 jvmMain/androidMain 提供。 */
interface HttpTransport {
    fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResponse
}
data class HttpResponse(val code: Int, val body: String)

/** zip 写入抽象：JVM 用 java.util.zip.ZipOutputStream，Android 用同名实现。 */
interface ZipWriter {
    fun put(entryName: String, content: ByteArray)
    fun finish()
}
interface ZipFactory { fun create(path: String): ZipWriter? }

/** 旧三端凭证解密（Android Keystore / Windows DPAPI / Flutter 平台通道）。 */
interface LegacyCrypto {
    fun decrypt(purpose: String, stored: String): String?
}

/** 日志派发：JVM 用有界队列守护线程，Android 用单线程 Handler；默认同步执行便于单测。 */
fun interface LogDispatcher { fun dispatch(block: () -> Unit) }
object DirectLogDispatcher : LogDispatcher {
    override fun dispatch(block: () -> Unit) { block() }
}
