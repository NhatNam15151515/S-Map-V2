@file:Suppress("MagicNumber")

package com.smap.core.sync

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AuthApiClientTest {
    @Test
    fun googleSignInRefreshAndLogoutWorkAgainstGoContract() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "access_token": "jwt-1",
                  "refresh_token": "ref-1",
                  "user": { "id": "u-1", "email": "nam@smap.vn", "display_name": "Nam" }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "access_token": "jwt-2",
                  "refresh_token": "ref-2",
                  "user": { "id": "u-1", "email": "nam@smap.vn", "display_name": "Nam" }
                }
                """.trimIndent()
            )
        )
        server.enqueue(MockResponse().setResponseCode(204))
        server.start()
        try {
            val api = OkHttpAuthApiClient(server.url("/").toString())
            val signedIn = api.signInWithGoogle("google-id-token")
            assertEquals("jwt-1", signedIn.accessToken)
            assertEquals("nam@smap.vn", signedIn.email)

            val refreshed = api.refresh(signedIn.refreshToken)
            assertEquals("jwt-2", refreshed.accessToken)

            assertTrue(api.logout(refreshed.refreshToken))
        } finally {
            server.shutdown()
        }
    }
}
