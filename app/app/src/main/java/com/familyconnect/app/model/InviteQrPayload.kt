package com.familyconnect.app.model

/**
 * The text inside a FamilyConnect invite QR code: `familyconnect://join?code=<TOKEN>`,
 * where TOKEN is the canonical 16-character Family Invite Token (Crockford Base32, uppercase).
 * The same token is shown under the QR for typing, so scanning and typing claim the same way.
 */
internal object InviteQrPayload {
    private const val PREFIX = "familyconnect://join?code="
    private val canonicalToken = Regex("^[0-9A-HJKMNP-TV-Z]{16}$")

    fun encode(token: String): String {
        require(canonicalToken.matches(token)) { "Not a canonical Family Invite Token" }
        return PREFIX + token
    }

    /** The canonical token in a scanned payload, or null when the QR is not a FamilyConnect invite. */
    fun decode(raw: String?): String? = raw?.trim()
        ?.takeIf { it.startsWith(PREFIX) }
        ?.removePrefix(PREFIX)
        ?.takeIf(canonicalToken::matches)
}
