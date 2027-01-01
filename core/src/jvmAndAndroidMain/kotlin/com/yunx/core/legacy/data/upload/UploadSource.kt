package com.yunx.core.legacy.data.upload

import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Shared-core upload source. Android SAF and Windows paths are adapted by platform layers
 * to a path or byte array; AI-3 owns platform file pickers.
 */
data class UploadSource(
    val path: String = "",
    val bytes: ByteArray? = null,
    val name: String,
    val size: Long = bytes?.size?.toLong() ?: File(path).length(),
    val mimeType: String = "application/octet-stream"
) {
    fun open(start: Long = 0L, end: Long = size): InputStream {
        if (start < 0 || end < start || end > size) throw IllegalArgumentException("invalid upload range")
        val raw: InputStream = if (bytes != null) {
            java.io.ByteArrayInputStream(bytes, start.toInt(), (end - start).toInt())
        } else {
            val fis = FileInputStream(path)
            try { fis.channel.position(start) } catch (_: Exception) {
                fis.skip(start)
            }
            fis
        }
        return if (bytes != null) raw else BoundedInputStream(raw, end - start)
    }

    private class BoundedInputStream(private val input: InputStream, private var remaining: Long) : FilterInputStream(input) {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = super.read()
            if (b >= 0) remaining--
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = super.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }
        override fun close() = super.close()
    }
}
