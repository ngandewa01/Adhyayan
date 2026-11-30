package app.adhyayandesk.lock

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Stores the app PIN as a salted hash (never the PIN itself), and counts wrong tries.
 * New PINs use PBKDF2. A PIN saved by an older version (plain SHA-256) still works, and is saved again with PBKDF2 on the next correct unlock.
 */
class LockStore(context: Context) {
    private val prefs = context.getSharedPreferences("lock", Context.MODE_PRIVATE)

    val hasPin: Boolean get() = prefs.contains("hash")
    var biometricOn: Boolean
        get() = prefs.getBoolean("bio", true)
        set(v) = prefs.edit().putBoolean("bio", v).apply()

    /** Wrong PINs in a row. */
    val wrongTries: Int get() = prefs.getInt("wrong", 0)
    /** Time (epoch ms) until which the PIN is not asked; 0 = not locked. */
    val lockedUntil: Long get() = prefs.getLong("until", 0L)

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString("salt", salt.toHex())
            .putString("hash", pbkdf2(pin, salt).toHex())
            .putString("scheme", SCHEME)
            .commit()
    }

    fun verify(pin: String): Boolean {
        val salt = prefs.getString("salt", null)?.hexToBytes() ?: return false
        val expected = prefs.getString("hash", null) ?: return false
        if (prefs.getString("scheme", "") == SCHEME) {
            return MessageDigest.isEqual(pbkdf2(pin, salt).toHex().toByteArray(), expected.toByteArray())
        }
        // a PIN saved by an older version: check it the old way; on a match, save it again with the new scheme
        val ok = MessageDigest.isEqual(oldHash(pin, salt).toHex().toByteArray(), expected.toByteArray())
        if (ok) setPin(pin)
        return ok
    }

    /** Counts a wrong PIN. From the 5th in a row the PIN is locked: 30 s, then doubling, up to 15 minutes. */
    fun recordWrong() {
        val n = wrongTries + 1
        val waitMs = if (n < 5) 0L else (30_000L shl (n - 5).coerceAtMost(5)).coerceAtMost(15 * 60_000L)
        prefs.edit().putInt("wrong", n).putLong("until", if (waitMs > 0) System.currentTimeMillis() + waitMs else 0L).commit()
    }

    /** Called after a correct PIN. */
    fun resetWrong() {
        prefs.edit().remove("wrong").remove("until").apply()
    }

    private fun pbkdf2(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 100_000, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun oldHash(pin: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        var d = salt + pin.toByteArray()
        repeat(10_000) { d = md.digest(d) }
        return d
    }

    private companion object {
        const val SCHEME = "pbkdf2-sha256-100k"
    }
}

internal fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
internal fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
