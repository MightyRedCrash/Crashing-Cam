package com.crashing.cam.auth

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Abstraction for persisting salted access-key hashes and active session tokens.
 */
interface AuthStore {
    fun getKeyHash(): String?
    fun setKeyHash(hash: String)
    fun getTokens(): Set<String>
    fun setTokens(tokens: Set<String>)
    fun isDefaultKey(): Boolean
    fun setIsDefaultKey(isDefault: Boolean)
}

/**
 * In-memory AuthStore for JVM unit tests.
 */
class InMemoryAuthStore : AuthStore {
    private var keyHash: String? = null
    private var tokens: Set<String> = emptySet()
    private var defaultKey: Boolean = true

    override fun getKeyHash(): String? = keyHash
    override fun setKeyHash(hash: String) {
        keyHash = hash
    }

    override fun getTokens(): Set<String> = tokens
    override fun setTokens(tokens: Set<String>) {
        this.tokens = tokens.toSet()
    }

    override fun isDefaultKey(): Boolean = defaultKey
    override fun setIsDefaultKey(isDefault: Boolean) {
        defaultKey = isDefault
    }
}

/**
 * SharedPreferences-backed AuthStore for Android runtime.
 */
class AndroidAuthStore(context: Context) : AuthStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getKeyHash(): String? = prefs.getString(KEY_HASH, null)

    override fun setKeyHash(hash: String) {
        prefs.edit().putString(KEY_HASH, hash).apply()
    }

    override fun getTokens(): Set<String> =
        prefs.getStringSet(KEY_TOKENS, emptySet())?.toSet() ?: emptySet()

    override fun setTokens(tokens: Set<String>) {
        prefs.edit().putStringSet(KEY_TOKENS, tokens.toSet()).apply()
    }

    override fun isDefaultKey(): Boolean = prefs.getBoolean(KEY_IS_DEFAULT, true)

    override fun setIsDefaultKey(isDefault: Boolean) {
        prefs.edit().putBoolean(KEY_IS_DEFAULT, isDefault).apply()
    }

    companion object {
        private const val PREFS_NAME = "crashing_cam_auth"
        private const val KEY_HASH = "access_key_hash"
        private const val KEY_TOKENS = "session_tokens"
        private const val KEY_IS_DEFAULT = "is_default_key"
    }
}

/**
 * Manages salted SHA-256 camera access key verification and persistent device session tokens.
 */
class AuthManager(private val store: AuthStore) {

    private val lock = Any()
    private val random = SecureRandom()

    init {
        synchronized(lock) {
            if (store.getKeyHash().isNullOrBlank()) {
                val salt = generateRandomHex(16)
                val digest = sha256Hex(salt + DEFAULT_KEY)
                store.setKeyHash("$salt:$digest")
                store.setIsDefaultKey(true)
            }
        }
    }

    fun isDefaultKey(): Boolean = synchronized(lock) { store.isDefaultKey() }

    /**
     * Sets a new access key, storing only a salted SHA-256 hash and revoking all existing tokens.
     */
    fun setAccessKey(plainKey: String) {
        val normalized = plainKey.trim()
        require(normalized.length >= 4) { "La clave debe tener al menos 4 caracteres." }
        synchronized(lock) {
            val salt = generateRandomHex(16)
            val digest = sha256Hex(salt + normalized)
            store.setKeyHash("$salt:$digest")
            store.setIsDefaultKey(normalized == DEFAULT_KEY)
            store.setTokens(emptySet())
        }
    }

    /**
     * Verifies [plainKey] using constant-time comparison and returns a new persistent token on match.
     */
    fun authenticate(plainKey: String?): String? {
        if (plainKey == null) return null
        val candidate = plainKey.trim()
        if (candidate.isEmpty()) return null

        synchronized(lock) {
            val stored = store.getKeyHash() ?: return null
            val parts = stored.split(":", limit = 2)
            if (parts.size != 2) return null

            val salt = parts[0]
            val expectedHash = parts[1]
            val actualHash = sha256Hex(salt + candidate)
            if (!constantTimeEquals(expectedHash, actualHash)) {
                return null
            }

            val token = generateRandomHex(32)
            val current = store.getTokens().toMutableList()
            current.remove(token)
            current.add(token)
            while (current.size > MAX_TOKENS) {
                current.removeAt(0)
            }
            store.setTokens(current.toSet())
            return token
        }
    }

    fun isValidToken(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        synchronized(lock) {
            return store.getTokens().contains(token.trim())
        }
    }

    fun revokeToken(token: String?) {
        if (token.isNullOrBlank()) return
        synchronized(lock) {
            val current = store.getTokens().toMutableSet()
            if (current.remove(token.trim())) {
                store.setTokens(current)
            }
        }
    }

    private fun generateRandomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.toByteArray(Charsets.UTF_8)
        val bBytes = b.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(aBytes, bBytes)
    }

    companion object {
        const val DEFAULT_KEY = "crashing123"
        const val MAX_TOKENS = 32
    }
}
