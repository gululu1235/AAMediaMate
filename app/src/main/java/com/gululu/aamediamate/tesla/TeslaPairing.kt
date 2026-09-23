package com.gululu.aamediamate.tesla

import java.security.MessageDigest
import java.security.SecureRandom

/** In-memory, one-use pairing code with a global attempt limit and expiring sessions. */
internal class TeslaPairing(private val now: () -> Long) {
    private val random = SecureRandom()
    private var expiresAt = 0L
    private var attempts = 0
    private var token: String? = null
    private var tokenExpiresAt = 0L
    var code: String = ""
        private set

    init { reset() }

    @Synchronized fun reset(): String {
        code = (100000 + random.nextInt(900000)).toString()
        expiresAt = now() + 10 * 60_000L
        attempts = 0
        token = null
        tokenExpiresAt = 0
        return code
    }

    @Synchronized fun pair(candidate: String): String? {
        if (now() >= expiresAt || attempts >= 10 || token != null) return null
        attempts++
        if (!equal(code, candidate)) return null
        return ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }.also {
            token = it
            tokenExpiresAt = now() + 12 * 60 * 60_000L
        }
    }

    @Synchronized fun accepts(candidate: String?): Boolean =
        candidate != null && now() < tokenExpiresAt && token?.let { equal(it, candidate) } == true

    private fun equal(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
}
