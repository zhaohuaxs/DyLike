package me.lingci.lib.player.exo.smb

import me.lingci.lib.base.storage.smb.SmbAuthContexts

object SmbAuthManager {

    fun getContext(username: String?, password: String?, domain: String? = null) =
        SmbAuthContexts.getContext(username, password, domain)

}
