package me.lingci.lib.base.storage.smb

import jcifs.CIFSContext
import jcifs.smb.NtlmPasswordAuthenticator

object SmbAuthContexts {

    private val baseContext = SmbClientConfig.baseContext()

    fun fromHeaders(headers: Map<String, String>?): CIFSContext {
        val credentials = SmbAuthToken.decode(headerValue(headers, "Authorization"))
        return getContext(
            credentials?.username ?: headerValue(headers, "username")?.trim(),
            credentials?.password ?: headerValue(headers, "password"),
            credentials?.domain ?: headerValue(headers, "domain")?.trim()
        )
    }

    fun getContext(username: String?, password: String?, domain: String? = null): CIFSContext {
        val credentials = SmbAuthToken.normalize(username, password, domain)
        return if (credentials.username.isNullOrBlank()) {
            baseContext.withAnonymousCredentials()
        } else {
            baseContext.withCredentials(
                NtlmPasswordAuthenticator(
                    credentials.domain,
                    credentials.username,
                    credentials.password.orEmpty()
                )
            )
        }
    }

    private fun headerValue(headers: Map<String, String>?, name: String): String? {
        return headers?.entries?.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }
}
