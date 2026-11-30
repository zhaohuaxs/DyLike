package me.lingci.lib.base.storage.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SmbAuthContextsTest {

    @Test
    fun `normalizes domain prefixes and whitespace`() {
        val backslash = SmbAuthToken.normalize(" WORKGROUP\\alice ", " secret ", null)
        assertEquals("WORKGROUP", backslash.domain)
        assertEquals("alice", backslash.username)
        assertEquals(" secret ", backslash.password)

        val semicolon = SmbAuthToken.normalize("DOMAIN;bob", "password", null)
        assertEquals("DOMAIN", semicolon.domain)
        assertEquals("bob", semicolon.username)
    }

    @Test
    fun `blank username is anonymous but keeps whitespace password`() {
        val credentials = SmbAuthToken.normalize(" ", " ", null)
        assertNull(credentials.username)
        assertEquals(" ", credentials.password)
    }

    @Test
    fun `reads fallback headers case insensitively`() {
        assertNotNull(
            SmbAuthContexts.fromHeaders(
                mapOf(
                    "authorization" to "invalid",
                    "USERNAME" to "alice",
                    "Password" to "secret",
                    "Domain" to "WORKGROUP"
                )
            )
        )
        assertNotNull(SmbAuthContexts.fromHeaders(null))
    }
}
