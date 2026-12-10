package ua.ecoflowapp.jvm

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Crypto primitives for Android and desktop. secp160r1 is not offered by modern JCA
 * providers (Android's Conscrypt dropped it), so the tiny amount of curve math needed
 * for one ECDH exchange is implemented directly with BigInteger.
 */
object JvmCrypto {
    private val random = SecureRandom()

    fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)

    fun aesCbc(encrypt: Boolean, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        require(data.size % 16 == 0) { "AES input must be block aligned" }
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv),
        )
        return cipher.doFinal(data)
    }

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    /** Returns (private scalar, raw X||Y public key). */
    fun generateKeyPair(): Pair<ByteArray, ByteArray> {
        var d: BigInteger
        do {
            d = BigInteger(Secp160r1.N.bitLength(), random)
        } while (d.signum() == 0 || d >= Secp160r1.N)
        val q = Secp160r1.multiply(Secp160r1.G, d) ?: error("Invalid key")
        return toFixed(d, 21) to (toFixed(q.x, 20) + toFixed(q.y, 20))
    }

    /** Raw X||Y public key for a given private scalar (used by tests and the station simulator). */
    fun publicKeyOf(privateKey: ByteArray): ByteArray {
        val q = Secp160r1.multiply(Secp160r1.G, BigInteger(1, privateKey)) ?: error("Invalid key")
        return toFixed(q.x, 20) + toFixed(q.y, 20)
    }

    fun sharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray {
        require(peerPublicKey.size == 40) { "secp160r1 public key must be 40 bytes" }
        val peer = Secp160r1.Point(
            BigInteger(1, peerPublicKey.copyOfRange(0, 20)),
            BigInteger(1, peerPublicKey.copyOfRange(20, 40)),
        )
        require(Secp160r1.isOnCurve(peer)) { "Station public key is not on secp160r1" }
        val d = BigInteger(1, privateKey)
        val s = Secp160r1.multiply(peer, d) ?: error("ECDH produced the point at infinity")
        return toFixed(s.x, 20)
    }

    internal fun toFixed(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == size -> raw
            raw.size > size -> raw.copyOfRange(raw.size - size, raw.size)
            else -> ByteArray(size - raw.size) + raw
        }
    }
}

/** Short Weierstrass curve y^2 = x^3 + ax + b over GF(p), affine coordinates. */
internal object Secp160r1 {
    val P = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF7FFFFFFF", 16)
    val A = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF7FFFFFFC", 16)
    val B = BigInteger("1C97BEFC54BD7A8B65ACF89F81D4D4ADC565FA45", 16)
    val N = BigInteger("0100000000000000000001F4C8F927AED3CA752257", 16)
    val G = Point(
        BigInteger("4A96B5688EF573284664698968C38BB913CBFC82", 16),
        BigInteger("23A628553168947D59DCC912042351377AC5FB32", 16),
    )

    data class Point(val x: BigInteger, val y: BigInteger)

    fun isOnCurve(pt: Point): Boolean {
        if (pt.x.signum() < 0 || pt.x >= P || pt.y.signum() < 0 || pt.y >= P) return false
        val left = pt.y.multiply(pt.y).mod(P)
        val right = pt.x.pow(3).add(A.multiply(pt.x)).add(B).mod(P)
        return left == right
    }

    /** null represents the point at infinity. */
    fun add(p1: Point?, p2: Point?): Point? {
        if (p1 == null) return p2
        if (p2 == null) return p1
        val lambda = if (p1.x == p2.x) {
            if (p1.y.add(p2.y).mod(P).signum() == 0) return null
            p1.x.multiply(p1.x).multiply(THREE).add(A)
                .multiply(p1.y.shiftLeft(1).modInverse(P)).mod(P)
        } else {
            p2.y.subtract(p1.y).multiply(p2.x.subtract(p1.x).modInverse(P)).mod(P)
        }
        val x3 = lambda.multiply(lambda).subtract(p1.x).subtract(p2.x).mod(P)
        val y3 = lambda.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(P)
        return Point(x3, y3)
    }

    fun multiply(point: Point, scalar: BigInteger): Point? {
        var result: Point? = null
        var addend: Point? = point
        var k = scalar
        while (k.signum() > 0) {
            if (k.testBit(0)) result = add(result, addend)
            addend = add(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    private val THREE = BigInteger.valueOf(3)
}
