package com.gululu.aamediamate.localhttp

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * One-use, time-limited pairing codes backed by persistent remembered device token hashes.
 * Stopping the service keeps remembered devices; forgetting a device revokes it immediately.
 */
internal class LocalHttpPairing(
    private val now: () -> Long,
    private val store: LocalHttpDeviceStore = InMemoryLocalHttpDeviceStore(),
    private val wallClock: () -> Long = System::currentTimeMillis
) {
    private val random = SecureRandom()
    private val devices = LinkedHashMap<String, RememberedDevice>()
    private var currentCode: String = ""
    private var expiresAt = 0L
    private var attempts = 0
    private var codeUsed = false

    init {
        store.load().take(MAX_DEVICES).forEach { device ->
            devices[device.id] = device
        }
        refreshCode()
    }

    /** Active 6-digit pairing code, or empty when consumed, locked out, or expired. */
    val code: String
        @Synchronized get() = if (isCodeActive()) currentCode else ""

    @Synchronized fun rememberedDevices(): List<RememberedDevice> =
        devices.values.sortedByDescending { it.lastSeenAtMs }

    /** Issues a fresh ten-minute pairing code without revoking remembered devices. */
    @Synchronized fun refreshCode(): String {
        currentCode = (100000 + random.nextInt(900000)).toString()
        expiresAt = now() + CODE_TTL_MS
        attempts = 0
        codeUsed = false
        return currentCode
    }

    /** Clears the active pairing code when the service stops while preserving remembered devices. */
    @Synchronized fun clearActiveCode() {
        currentCode = ""
        expiresAt = 0L
        attempts = 0
        codeUsed = true
    }

    /** Revokes all remembered devices and issues a fresh ten-minute pairing code. */
    @Synchronized fun reset(): String {
        devices.clear()
        store.save(emptyList())
        return refreshCode()
    }

    /** Removes a single remembered device by ID. Returns true if it existed. */
    @Synchronized fun forgetDevice(deviceId: String): Boolean {
        if (devices.remove(deviceId) == null) return false
        store.save(devices.values.toList())
        return true
    }

    /** Removes all remembered devices without issuing a new pairing code. */
    @Synchronized fun forgetAllDevices() {
        if (devices.isEmpty()) return
        devices.clear()
        store.save(emptyList())
    }

    @Synchronized fun pair(candidate: String, userAgent: String? = null): String? {
        if (!isCodeActive()) return null
        attempts++
        if (!equal(currentCode, candidate)) return null
        codeUsed = true
        val token = ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val tokenHash = SharedPrefsLocalHttpDeviceStore.sha256Hex(token)
        val timestamp = wallClock()
        val device = RememberedDevice(
            id = UUID.randomUUID().toString(),
            name = SharedPrefsLocalHttpDeviceStore.describeDevice(userAgent),
            tokenHash = tokenHash,
            pairedAtMs = timestamp,
            lastSeenAtMs = timestamp
        )
        evictIfFull()
        devices[device.id] = device
        store.save(devices.values.toList())
        return token
    }

    @Synchronized fun accepts(candidate: String?): Boolean {
        if (candidate.isNullOrEmpty() || devices.isEmpty()) return false
        val candidateHash = SharedPrefsLocalHttpDeviceStore.sha256Hex(candidate)
        var matched: RememberedDevice? = null
        // Scan all entries to avoid early-exit timing leaks.
        for (device in devices.values) {
            if (equal(device.tokenHash, candidateHash)) {
                matched = device
            }
        }
        val found = matched ?: return false
        val timestamp = wallClock()
        if (timestamp - found.lastSeenAtMs >= LAST_SEEN_TOUCH_INTERVAL_MS) {
            devices[found.id] = found.copy(lastSeenAtMs = timestamp)
            store.save(devices.values.toList())
        }
        return true
    }

    private fun isCodeActive(): Boolean =
        currentCode.isNotEmpty() && !codeUsed && attempts < MAX_ATTEMPTS && now() < expiresAt

    private fun evictIfFull() {
        while (devices.size >= MAX_DEVICES) {
            val oldest = devices.values.minByOrNull { it.lastSeenAtMs } ?: break
            devices.remove(oldest.id)
        }
    }

    private fun equal(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    companion object {
        internal const val CODE_TTL_MS = 10 * 60_000L
        private const val MAX_ATTEMPTS = 10
        private const val MAX_DEVICES = 16
        private const val LAST_SEEN_TOUCH_INTERVAL_MS = 60_000L
    }
}
