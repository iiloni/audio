package org.iloni.audio.probe

import android.content.Context
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.asKotlinRandom

/** Labels in place of addresses and names: the same for the same thing on this install, and unrelated on another. */
class Redaction(
    private val key: ByteArray,
) {
    fun label(
        kind: String,
        value: String?,
    ): String? {
        if (value.isNullOrBlank()) return null
        val mac = Mac.getInstance(ALGORITHM).apply { init(SecretKeySpec(key, ALGORITHM)) }
        val digest = mac.doFinal(value.trim().lowercase().toByteArray())
        return "$kind-" + digest.take(LABEL_BYTES).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val ALGORITHM = "HmacSHA256"
        private const val LABEL_BYTES = 4
        private const val KEY_BYTES = 32
        private const val KEY_NAME = "key"
        private val lock = Any()

        /** The key never leaves the app's own storage, and no report has it. */
        fun of(context: Context): Redaction =
            synchronized(lock) {
                val preferences = context.getSharedPreferences("probe-redaction", Context.MODE_PRIVATE)
                val stored = preferences.getString(KEY_NAME, null)
                if (stored != null) {
                    return Redaction(stored.hexToByteArray())
                }
                val key =
                    java.security
                        .SecureRandom()
                        .asKotlinRandom()
                        .nextBytes(KEY_BYTES)
                preferences.edit().putString(KEY_NAME, key.toHexString()).commit()
                Redaction(key)
            }
    }
}
