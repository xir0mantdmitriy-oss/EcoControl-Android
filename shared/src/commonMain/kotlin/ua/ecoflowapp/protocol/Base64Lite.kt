package ua.ecoflowapp.protocol

/** Minimal standard Base64 (RFC 4648, with padding). Kept local to avoid opt-in APIs. */
object Base64Lite {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE = IntArray(128) { -1 }.also { table ->
        ALPHABET.forEachIndexed { i, c -> table[c.code] = i }
    }

    fun encode(data: ByteArray): String = buildString((data.size + 2) / 3 * 4) {
        var i = 0
        while (i + 2 < data.size) {
            val n = (data.u8(i) shl 16) or (data.u8(i + 1) shl 8) or data.u8(i + 2)
            append(ALPHABET[(n shr 18) and 63]); append(ALPHABET[(n shr 12) and 63])
            append(ALPHABET[(n shr 6) and 63]); append(ALPHABET[n and 63])
            i += 3
        }
        when (data.size - i) {
            1 -> {
                val n = data.u8(i) shl 16
                append(ALPHABET[(n shr 18) and 63]); append(ALPHABET[(n shr 12) and 63]); append("==")
            }
            2 -> {
                val n = (data.u8(i) shl 16) or (data.u8(i + 1) shl 8)
                append(ALPHABET[(n shr 18) and 63]); append(ALPHABET[(n shr 12) and 63])
                append(ALPHABET[(n shr 6) and 63]); append('=')
            }
        }
    }

    /** Strict decode (like Python `b64decode(validate=True)`); throws on invalid input. */
    fun decode(text: String): ByteArray {
        require(text.length % 4 == 0) { "Base64 length must be a multiple of 4" }
        val padding = when {
            text.endsWith("==") -> 2
            text.endsWith("=") -> 1
            else -> 0
        }
        val out = ByteArray(text.length / 4 * 3 - padding)
        var o = 0
        var i = 0
        while (i < text.length) {
            var n = 0
            for (k in 0 until 4) {
                val c = text[i + k]
                val v = if (c == '=' && i + k >= text.length - padding) 0
                else if (c.code < 128 && DECODE[c.code] >= 0) DECODE[c.code]
                else throw IllegalArgumentException("Invalid Base64 character: $c")
                n = (n shl 6) or v
            }
            if (o < out.size) out[o++] = (n shr 16).toByte()
            if (o < out.size) out[o++] = (n shr 8).toByte()
            if (o < out.size) out[o++] = n.toByte()
            i += 4
        }
        return out
    }

    /** True when [bytes] look like strict Base64 text (only alphabet characters and correct padding). */
    fun looksLikeBase64(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size % 4 != 0) return false
        var seenPad = 0
        for ((index, b) in bytes.withIndex()) {
            val c = b.toInt() and 0xFF
            if (c == '='.code) {
                if (index < bytes.size - 2) return false
                seenPad++
                continue
            }
            if (seenPad > 0) return false
            if (c >= 128 || DECODE[c] < 0) return false
        }
        return true
    }
}
