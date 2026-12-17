package com.crashing.cam.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthManagerTest {

    @Test
    fun defaultKeyWorksAndStoresSaltedHash() {
        val store = InMemoryAuthStore()
        val auth = AuthManager(store)

        assertTrue(auth.isDefaultKey())
        val stored = store.getKeyHash()
        assertNotNull(stored)
        assertFalse(stored!!.contains(AuthManager.DEFAULT_KEY))
        assertTrue(stored.contains(":"))

        val token = auth.authenticate(AuthManager.DEFAULT_KEY)
        assertNotNull(token)
        assertTrue(auth.isValidToken(token))
        assertNull(auth.authenticate("wrongpass"))
    }

    @Test
    fun changingKeyRevokesPreviousTokens() {
        val store = InMemoryAuthStore()
        val auth = AuthManager(store)

        val oldToken = auth.authenticate(AuthManager.DEFAULT_KEY)
        assertNotNull(oldToken)
        assertTrue(auth.isValidToken(oldToken))

        auth.setAccessKey("MiClaveSegura2026")
        assertFalse(auth.isDefaultKey())
        assertFalse(auth.isValidToken(oldToken))
        assertNull(auth.authenticate(AuthManager.DEFAULT_KEY))

        val newToken = auth.authenticate("MiClaveSegura2026")
        assertNotNull(newToken)
        assertNotEquals(oldToken, newToken)
        assertTrue(auth.isValidToken(newToken))

        auth.revokeToken(newToken)
        assertFalse(auth.isValidToken(newToken))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsShortKey() {
        val auth = AuthManager(InMemoryAuthStore())
        auth.setAccessKey("123")
    }

    @Test
    fun enforcesMaxTokenCapacity() {
        val auth = AuthManager(InMemoryAuthStore())
        auth.setAccessKey("secret123")
        val tokens = (1..40).mapNotNull { auth.authenticate("secret123") }
        assertEquals(40, tokens.size)
        assertFalse(auth.isValidToken(tokens.first()))
        assertTrue(auth.isValidToken(tokens.last()))
    }
}
