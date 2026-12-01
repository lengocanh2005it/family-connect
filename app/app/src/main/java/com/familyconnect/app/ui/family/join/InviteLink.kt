package com.familyconnect.app.ui.family.join

import com.familyconnect.app.model.InviteQrPayload
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reads the invite code from a link that opened the app (W3-N7):
 * - the verified app link `https://<host>/join#<code>`, the same text as the QR ([InviteQrPayload]);
 * - `familyconnect://join?code=<code>`, the landing page's "Open in FamilyConnect" button.
 * Anything else gives null. The code is only prefilled: joining still needs a tap.
 */
internal class InviteLinkParser(private val qrPayload: InviteQrPayload) {
    fun code(link: String?): String? {
        if (link == null) return null
        qrPayload.decode(link)?.let { return it }
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals(APP_SCHEME, ignoreCase = true) || !uri.host.equals("join", ignoreCase = true)) return null
        if (!uri.path.isNullOrEmpty() && uri.path != "/") return null
        val code = uri.rawQuery?.split('&')
            ?.map { it.split('=', limit = 2) }
            ?.singleOrNull { it.first() == "code" }
            ?.getOrNull(1)
            ?: return null
        return canonicalInviteCode(code)
    }

    private companion object {
        const val APP_SCHEME = "familyconnect"
    }
}

/**
 * The invite code from the last link that opened the app, kept in memory until the signed-in
 * navigation takes it, so a link opened while signed out still lands on the join screen after login.
 */
@Singleton
internal class PendingInviteLink @Inject constructor(private val parser: InviteLinkParser) {
    private val _code = MutableStateFlow<String?>(null)
    val code: StateFlow<String?> = _code.asStateFlow()

    /** Keeps the code of [link] if it is an invite link; any other link leaves the pending code alone. */
    fun offer(link: String?) {
        parser.code(link)?.let { _code.value = it }
    }

    fun consume(code: String) {
        _code.compareAndSet(code, null)
    }
}
