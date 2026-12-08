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

    @Test
    fun `percent encoded characters stay literal and are not decoded twice`() {
        val credentials = SmbAuthToken.normalize("user%20name", "p%40ss%2Fword", "WORKGROUP")

        assertEquals("user%20name", credentials.username)
        assertEquals("p%40ss%2Fword", credentials.password)
        assertEquals("WORKGROUP", credentials.domain)
    }

    @Test
    fun `at sign stays in username and is not treated as domain`() {
        val credentials = SmbAuthToken.normalize("alice@example.com", "secret", null)

        assertEquals("alice@example.com", credentials.username)
        assertEquals("secret", credentials.password)
        assertNull(credentials.domain)
    }

    @Test
    fun `non smb authorization values are ignored`() {
        assertNull(SmbAuthToken.decode(null))
        assertNull(SmbAuthToken.decode("Basic YWxpY2U6c2VjcmV0"))
    }
}
