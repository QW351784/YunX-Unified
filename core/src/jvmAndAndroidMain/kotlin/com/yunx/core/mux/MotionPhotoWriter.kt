/*
 * YunX (云析) - Unified shared core, mux stream (AI-4).
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.yunx.core.mux

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Live Photo（动态照片）封装：静图 JPEG + 动图视频（MP4）合成**一个文件**。
 *
 * 结构（照真机产物）：`SOI → APP0(JFIF 若有) → APP1 XMP → APP1 Exif(OPPO 暗号) → JPEG 数据 → EOI → MP4`；
 * XMP 用新式 `GCamera:MotionPhoto*` + `Container:Directory`，只声明视频 `Item:Length`；
 * 追加 OPPO/realme 相册识别的 `oplus_8388608` Exif 暗号；视频原样搬运不重编码。
 * 另提供 iQOO/vivo 原生双文件格式 `writeVivoPair`（JPG + MP4 同 livephoto ID）。
 *
 * 与 Android 参考版的差异：纯 JVM 实现（无 BitmapFactory），因此静图必须是可由头字节识别的 JPEG /
 * HEIC；非 JPEG 静图（如 webp）由调用方在平台侧先转码，否则返回 false 明确失败。
 */
object MotionPhotoWriter {

    private val XMP_IDENTIFIER = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)

    private const val VIVO_LIVE_PHOTO_ID_LENGTH = 28
    private const val VIVO_CAMERA_ALBUM_LENGTH = 47
    private val VIVO_INDEX_SIGNATURE = byteArrayOf(
        0x1B, 0x2A, 0x39, 0x48, 0x57, 0x66, 0x75, 0x84.toByte(), 0x93.toByte(), 0xA2.toByte(), 0xB3.toByte()
    )

    /** OPPO 相册识别「动态照片」的 116 字节 Exif 模板（UserComment=oplus_8388608）。 */
    private const val OPPO_EXIF_HEX =
        "FFE100724578696600004D4D002A0000000800040100000400000001000005A001010004000000010000043C" +
            "87690004000000010000003E011200030000000100000000000000000002928600020000000E0000005C" +
            "920800040000000100000000000000006F706C75735F3833383836303800"

    private fun oppoExif(width: Int, height: Int): ByteArray {
        val bytes = ByteArray(OPPO_EXIF_HEX.length / 2) { i ->
            OPPO_EXIF_HEX.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        if (width > 0 && height > 0) {
            bytes[28] = (width ushr 24).toByte(); bytes[29] = (width ushr 16).toByte()
            bytes[30] = (width ushr 8).toByte(); bytes[31] = width.toByte()
            bytes[40] = (height ushr 24).toByte(); bytes[41] = (height ushr 16).toByte()
            bytes[42] = (height ushr 8).toByte(); bytes[43] = height.toByte()
        }
        return bytes
    }

    /** 从 JPEG 头字节解析 SOF 宽高（不依赖 BitmapFactory；解析失败返回 0,0 保留模板尺寸）。 */
    fun jpegSizeBytes(head: ByteArray): Pair<Int, Int> = runCatching {
        var i = 2
        while (i + 9 < head.size) {
            if (head[i].toInt() and 0xFF != 0xFF) { i++; continue }
            val marker = head[i + 1].toInt() and 0xFF
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue }
            val len = ((head[i + 2].toInt() and 0xFF) shl 8) or (head[i + 3].toInt() and 0xFF)
            if (len < 2) break
            val isSof = marker in 0xC0..0xC3 || marker in 0xC5..0xC7 || marker in 0xC9..0xCB || marker in 0xCD..0xCF
            if (isSof) {
                val h = ((head[i + 5].toInt() and 0xFF) shl 8) or (head[i + 6].toInt() and 0xFF)
                val w = ((head[i + 7].toInt() and 0xFF) shl 8) or (head[i + 8].toInt() and 0xFF)
                return@runCatching w to h
            }
            i += 2 + len
        }
        0 to 0
    }.getOrDefault(0 to 0)

    /** 从 JPEG 文件读前 256KB 解析宽高。 */
    fun jpegSize(still: File): Pair<Int, Int> {
        val buf = ByteArray(minOf(still.length(), 256 * 1024L).toInt())
        FileInputStream(still).use { input ->
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n <= 0) break
                off += n
            }
        }
        return jpegSizeBytes(buf)
    }

    private fun isJpeg(still: File): Boolean {
        val head = ByteArray(2)
        val n = runCatching { FileInputStream(still).use { it.read(head) } }.getOrDefault(-1)
        return n >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()
    }

    /**
     * 合成单文件动态照片：[stillJpeg]（JPEG）+ [motion]（MP4）→ [outFile]。
     * 失败（动图为空、静图非 JPEG、写出为空）返回 false，由调用方给出可见错误。
     */
    fun write(stillJpeg: File, motion: File, outFile: File): Boolean {
        if (motion.length() <= 0L || !stillJpeg.isFile) return false
        if (!isJpeg(stillJpeg)) return false
        val head = ByteArray(8)
        val read = runCatching { FileInputStream(stillJpeg).use { it.read(head) } }.getOrDefault(-1)
        if (read < 4) return false
        val insertAt = jfifEndOffset(head)
        val (w, h) = jpegSize(stillJpeg)
        val xmp = xmpPacket(motion.length())
        val exif = oppoExif(w, h)
        outFile.parentFile?.mkdirs()
        return runCatching {
            FileOutputStream(outFile).use { out ->
                FileInputStream(stillJpeg).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var remaining = insertAt.toLong()
                    while (remaining > 0) {
                        val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        out.write(buffer, 0, n); remaining -= n
                    }
                    out.write(app1Segment(xmp))
                    out.write(exif)
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                    }
                }
                FileInputStream(motion).use { it.copyTo(out) }
            }
            outFile.length() > 0L
        }.getOrElse {
            runCatching { outFile.delete() }
            false
        }
    }

    /** 插入点：APP0(JFIF) 之后（下一段起点 = 4 + 长度值），否则紧跟 SOI（偏移 2）。 */
    fun jfifEndOffset(head: ByteArray): Int {
        if (head.size < 6) return 2
        if (head[2] != 0xFF.toByte() || head[3] != 0xE0.toByte()) return 2
        val segmentLength = ((head[4].toInt() and 0xFF) shl 8) or (head[5].toInt() and 0xFF)
        return 4 + segmentLength
    }

    private fun app1Segment(xmp: ByteArray): ByteArray {
        val payloadSize = XMP_IDENTIFIER.size + xmp.size
        val length = payloadSize + 2
        val segment = ByteArray(4 + payloadSize)
        segment[0] = 0xFF.toByte(); segment[1] = 0xE1.toByte()
        segment[2] = ((length shr 8) and 0xFF).toByte(); segment[3] = (length and 0xFF).toByte()
        System.arraycopy(XMP_IDENTIFIER, 0, segment, 4, XMP_IDENTIFIER.size)
        System.arraycopy(xmp, 0, segment, 4 + XMP_IDENTIFIER.size, xmp.size)
        return segment
    }

    fun xmpPacket(videoLength: Long): ByteArray {
        val xml = buildString {
            append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n")
            append(" <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n")
            append("  <rdf:Description rdf:about=\"\"\n")
            append("    xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\"\n")
            append("    xmlns:OpCamera=\"http://ns.oplus.com/photos/1.0/camera/\"\n")
            append("    xmlns:Container=\"http://ns.google.com/photos/1.0/container/\"\n")
            append("    xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\"\n")
            append("   GCamera:MotionPhoto=\"1\"\n")
            append("   GCamera:MotionPhotoVersion=\"1\"\n")
            append("   GCamera:MotionPhotoPresentationTimestampUs=\"0\"\n")
            append("   OpCamera:MotionPhotoPrimaryPresentationTimestampUs=\"0\"\n")
            append("   OpCamera:MotionPhotoOwner=\"oplus\"\n")
            append("   OpCamera:OLivePhotoVersion=\"2\"\n")
            append("   OpCamera:VideoLength=\"$videoLength\">\n")
            append("   <Container:Directory>\n")
            append("    <rdf:Seq>\n")
            append("     <rdf:li rdf:parseType=\"Resource\">\n")
            append("      <Container:Item Item:Mime=\"image/jpeg\" Item:Semantic=\"Primary\" ")
            append("Item:Length=\"0\" Item:Padding=\"0\"/>\n")
            append("     </rdf:li>\n")
            append("     <rdf:li rdf:parseType=\"Resource\">\n")
            append("      <Container:Item Item:Mime=\"video/mp4\" Item:Semantic=\"MotionPhoto\" ")
            append("Item:Length=\"$videoLength\"/>\n")
            append("     </rdf:li>\n")
            append("    </rdf:Seq>\n")
            append("   </Container:Directory>\n")
            append("  </rdf:Description>\n")
            append(" </rdf:RDF>\n")
            append("</x:xmpmeta>")
        }
        return xml.toByteArray(Charsets.UTF_8)
    }

    // ---------- vivo / iQOO 原生双文件格式 ----------

    fun vivoLivePhotoId(now: Long = System.currentTimeMillis(), randomHex: String = java.util.UUID.randomUUID().toString().replace("-", "")): String =
        now.toString().takeLast(13) + randomHex.take(15)

    fun vivoJpegTail(livePhotoId: String, model: String = "vivo"): ByteArray {
        require(livePhotoId.length == VIVO_LIVE_PHOTO_ID_LENGTH) { "vivo livephoto id 必须为 $VIVO_LIVE_PHOTO_ID_LENGTH 位" }
        val json = ("{\"com.android.camera.joint.fullview.orientation\":0," +
            "\"com.android.camera.fisheye\":-1," +
            "\"com.android.camera.takenmodel\":\"${model.jsonEscaped()}\"," +
            "\"com.android.camera.watermarkVersion\":null," +
            "\"com.android.camera.camerafacing\":\"FACING_BACK\"," +
            "\"com.android.camera.livephoto\":\"$livePhotoId\"," +
            "\"version\":2104," +
            "\"com.android.camera.joint.fullview\":false}").toByteArray(Charsets.UTF_8)
        return ByteArrayOutputStream().apply {
            write("vivo".toByteArray(Charsets.US_ASCII))
            write(json)
            writeInt32(json.size)
            writeCameraAlbum(livePhotoId)
        }.toByteArray()
    }

    fun vivoUuidBox(livePhotoId: String, model: String = "vivo", imageTime: Int = 0): ByteArray {
        require(livePhotoId.length == VIVO_LIVE_PHOTO_ID_LENGTH) { "vivo livephoto id 必须为 $VIVO_LIVE_PHOTO_ID_LENGTH 位" }
        val json = ("{\"com.android.camera.takenmodel\":\"${model.jsonEscaped()}\"," +
            "\"com.android.camera.camerafacing\":\"0\"," +
            "\"com.android.camera.imageTime\":$imageTime," +
            "\"com.android.camera.moduleid\":\"motion_deblur\"," +
            "\"com.android.camera.livephoto\":\"$livePhotoId\"," +
            "\"version\":2104," +
            "\"com.android.camera.faceInfo\":{}}").toByteArray(Charsets.UTF_8)
        val payload = ByteArrayOutputStream().apply {
            write("vivo".toByteArray(Charsets.US_ASCII))
            write(json)
            writeInt32(json.size)
            writeCameraAlbum(livePhotoId)
        }.toByteArray()
        return ByteArrayOutputStream().apply {
            writeInt32(payload.size + 24)
            write("uuid".toByteArray(Charsets.US_ASCII))
            write("vivoMediaExtInfo".toByteArray(Charsets.US_ASCII))
            write(payload)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeCameraAlbum(livePhotoId: String) {
        write("cameralbum!".toByteArray(Charsets.US_ASCII))
        writeInt32(VIVO_CAMERA_ALBUM_LENGTH)
        write(livePhotoId.toByteArray(Charsets.US_ASCII))
        write(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        write(VIVO_INDEX_SIGNATURE)
    }

    private fun String.jsonEscaped(): String = replace("\\", "\\\\").replace("\"", "\\\"")

    private fun ByteArrayOutputStream.writeInt32(value: Int) {
        write(value ushr 24); write(value ushr 16); write(value ushr 8); write(value)
    }

    /** vivo 双文件：静图 JPG + 尾部 cameralbum；动图 MP4 + 尾部 vivoMediaExtInfo uuid box。 */
    fun writeVivoPair(
        stillJpeg: File, motion: File, imageOut: File, videoOut: File,
        livePhotoId: String = vivoLivePhotoId(), model: String = "vivo", imageTime: Int = 0,
    ): Boolean {
        if (motion.length() <= 0L || !stillJpeg.isFile || !isJpeg(stillJpeg)) return false
        return runCatching {
            FileOutputStream(imageOut).use { out ->
                FileInputStream(stillJpeg).use { it.copyTo(out) }
                out.write(vivoJpegTail(livePhotoId, model))
            }
            FileOutputStream(videoOut).use { out ->
                FileInputStream(motion).use { it.copyTo(out) }
                out.write(vivoUuidBox(livePhotoId, model, imageTime))
            }
            imageOut.length() > 0L && videoOut.length() > 0L
        }.getOrElse {
            runCatching { imageOut.delete(); videoOut.delete() }
            false
        }
    }
}
