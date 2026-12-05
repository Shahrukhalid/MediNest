package com.medinest.professional.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

data class PasswordHash(val hashHex: String, val saltHex: String, val iterations: Int)

/**
 * PBKDF2-HMAC-SHA256 with a 16-byte random salt and 256-bit output (platform JCA, no extra dependency).
 * The iteration count is stored per account so it can be raised later; accounts are re-hashed on next login.
 */
@Singleton
class PasswordHasher(val iterations: Int) {
    @Inject constructor() : this(DEFAULT_ITERATIONS)

    private val random = SecureRandom()

    fun hash(password: String): PasswordHash {
        val salt = ByteArray(16).also(random::nextBytes)
        return PasswordHash(derive(password, salt, iterations).toHex(), salt.toHex(), iterations)
    }

    fun verify(password: String, stored: PasswordHash): Boolean {
        val candidate = derive(password, stored.saltHex.hexToBytes(), stored.iterations)
        return MessageDigest.isEqual(candidate, stored.hashHex.hexToBytes())
    }

    fun needsRehash(stored: PasswordHash) = stored.iterations < iterations

    private fun derive(password: String, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, rounds, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val DEFAULT_ITERATIONS = 120_000
    }
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
private fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
