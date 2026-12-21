package com.smap.feature.settings

import com.smap.core.sync.AuthSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSessionTest {
    @Test
    fun resolveAccountProfilePrefersFirebaseSession() {
        val firebase = AccountProfile(uid = "fb-1", email = "fb@smap.vn", displayName = "Nam Firebase")
        val synced = AuthSession(
            accessToken = "token",
            refreshToken = "refresh",
            userId = "api-1",
            email = "api@smap.vn",
            displayName = "Nam API",
            apiBaseUrl = "https://api.smap.vn"
        )

        val resolved = resolveAccountProfile(firebase, synced)

        assertEquals(firebase, resolved)
    }

    @Test
    fun resolveAccountProfileFallsBackToSyncedSession() {
        val synced = AuthSession(
            accessToken = "token",
            refreshToken = "refresh",
            userId = "api-1",
            email = "api@smap.vn",
            displayName = "Nam API",
            apiBaseUrl = "https://api.smap.vn"
        )

        val resolved = resolveAccountProfile(null, synced)

        assertEquals(AccountProfile(uid = "api-1", email = "api@smap.vn", displayName = "Nam API"), resolved)
    }

    @Test
    fun resolveAccountProfileReturnsNullForGuest() {
        assertNull(resolveAccountProfile(null, null))
    }

    @Test
    fun isConfiguredApiUrlRejectsBlankAndPlaceholder() {
        assertFalse(isConfiguredApiUrl(""))
        assertFalse(isConfiguredApiUrl("https://api.example.invalid"))
        assertTrue(isConfiguredApiUrl("https://api.smap.vn"))
    }
}
