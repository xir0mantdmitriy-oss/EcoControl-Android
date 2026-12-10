package ua.ecoflowapp.platform

/*
 * Platform primitives. Both Android and desktop run on a JVM, so the actual
 * implementations live once in the `platform-jvm` module and the androidMain /
 * jvmMain files only delegate to it.
 */

expect fun md5(data: ByteArray): ByteArray

/** AES/CBC without padding. [data] size must be a multiple of 16. */
expect fun aesCbcEncryptNoPadding(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray

/** AES/CBC without padding. [data] size must be a multiple of 16. */
expect fun aesCbcDecryptNoPadding(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray

expect fun secureRandomBytes(count: Int): ByteArray

/** secp160r1 key pair. [publicKey] is the raw X||Y encoding, 20 bytes each, big-endian. */
class EcKeyPair(val privateKey: ByteArray, val publicKey: ByteArray)

expect fun secp160r1GenerateKeyPair(): EcKeyPair

/** ECDH on secp160r1: returns the X coordinate of privateKey * peerPublicKey, 20 bytes big-endian. */
expect fun secp160r1SharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray

expect fun currentTimeMillis(): Long

/** Current local timezone offset from UTC, in seconds (DST included). */
expect fun timezoneOffsetSeconds(): Int

expect fun logLine(tag: String, message: String)

/** Tiny persistent key-value store (SharedPreferences on Android, java.util.prefs on desktop). */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

expect fun createKeyValueStore(): KeyValueStore
