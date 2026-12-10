package ua.ecoflowapp.protocol

import ua.ecoflowapp.platform.aesCbcDecryptNoPadding
import ua.ecoflowapp.platform.aesCbcEncryptNoPadding

/** Session-level AES-CBC cipher (key and IV stay fixed for the whole session). */
sealed class SessionCipher(val key: ByteArray, val iv: ByteArray) {
    abstract fun encrypt(plain: ByteArray): ByteArray
    abstract fun decrypt(cipher: ByteArray): ByteArray
}

/** encrypt_type 7 (ECDH session): PKCS#7 padding. */
class Type7Cipher(key: ByteArray, iv: ByteArray) : SessionCipher(key, iv) {
    override fun encrypt(plain: ByteArray): ByteArray =
        aesCbcEncryptNoPadding(key, iv, Pkcs7.pad(plain))

    override fun decrypt(cipher: ByteArray): ByteArray {
        // The firmware decrypts only full blocks and ignores a trailing partial block.
        val aligned = cipher.size - cipher.size % 16
        if (aligned == 0) return cipher
        val decrypted = aesCbcDecryptNoPadding(key, iv, cipher.copyOf(aligned))
        return Pkcs7.unpadOrNull(decrypted) ?: decrypted
    }
}

/** encrypt_type 1: key = md5(sn), iv = md5(reversed sn), zero padding. */
class Type1Cipher(key: ByteArray, iv: ByteArray) : SessionCipher(key, iv) {
    override fun encrypt(plain: ByteArray): ByteArray {
        val paddedLen = (plain.size + 15) / 16 * 16
        return aesCbcEncryptNoPadding(key, iv, plain.copyOf(paddedLen))
    }

    override fun decrypt(cipher: ByteArray): ByteArray {
        if (cipher.size % 16 != 0) throw PacketException("type1 ciphertext is not block aligned")
        return aesCbcDecryptNoPadding(key, iv, cipher)
    }
}

object Pkcs7 {
    fun pad(data: ByteArray): ByteArray {
        val padLen = 16 - data.size % 16
        val out = data.copyOf(data.size + padLen)
        for (i in data.size until out.size) out[i] = padLen.toByte()
        return out
    }

    /** Same validation as PyCryptodome `unpad(..., style="pkcs7")`. */
    fun unpadOrNull(data: ByteArray): ByteArray? {
        if (data.isEmpty() || data.size % 16 != 0) return null
        val padLen = data.u8(data.size - 1)
        if (padLen < 1 || padLen > 16 || padLen > data.size) return null
        for (i in data.size - padLen until data.size) {
            if (data.u8(i) != padLen) return null
        }
        return data.copyOf(data.size - padLen)
    }
}
