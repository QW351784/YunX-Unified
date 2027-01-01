package com.yunx.core.legacy.util

/**
 * YunX (云析) shared core - dependency-free Base64 for Android API 24+ and desktop JVM.
 * Copyright (C) 2026 CYQawa; AGPL-3.0-or-later.
 */
object Base64Codec {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val URL_SAFE = 8
    private const val STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encodeToString(input: ByteArray, flags: Int = DEFAULT): String {
        val alphabet = if (flags and URL_SAFE != 0) URL else STD
        val sb = StringBuilder((input.size + 2) / 3 * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xff
            val has1 = i < input.size
            val b1 = if (has1) input[i++].toInt() and 0xff else 0
            val has2 = i < input.size
            val b2 = if (has2) input[i++].toInt() and 0xff else 0
            sb.append(alphabet[b0 ushr 2])
            sb.append(alphabet[((b0 and 3) shl 4) or (b1 ushr 4)])
            if (has1) sb.append(alphabet[((b1 and 15) shl 2) or (b2 ushr 6)]) else if (flags and NO_PADDING == 0) sb.append('=')
            if (has2) sb.append(alphabet[b2 and 63]) else if (flags and NO_PADDING == 0) sb.append('=')
        }
        return sb.toString()
    }

    fun encode(input: ByteArray, flags: Int = DEFAULT): ByteArray = encodeToString(input, flags).toByteArray(Charsets.US_ASCII)

    fun decode(str: String, flags: Int = DEFAULT): ByteArray = decode(str.toByteArray(Charsets.US_ASCII), flags)

    fun decode(input: ByteArray, flags: Int = DEFAULT): ByteArray {
        val alphabet = if (flags and URL_SAFE != 0) URL else STD
        val clean = input.toString(Charsets.US_ASCII).filter { !it.isWhitespace() && it != '=' }
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            val v = alphabet.indexOf(ch)
            if (v < 0) throw IllegalArgumentException("invalid base64 character: $ch")
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer ushr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }
}
