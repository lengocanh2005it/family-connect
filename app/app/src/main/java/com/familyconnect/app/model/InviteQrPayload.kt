package com.familyconnect.app.model

/**
 * The text inside a FamilyConnect invite QR code: the spec's join link `https://<host>/join#<TOKEN>`.
 * `host` is the host of the app's configured API base URL, so the same QR also opens as a web link.
 * TOKEN is the canonical 16-character Family Invite Token and sits in the fragment, which browsers
 * never send to a server, so it stays out of server logs. Scanning and typing claim the same token.
 */
internal class InviteQrPayload(host: String) {
    private val host = host.lowercase()

    init {
        require(hostPattern.matches(this.host)) { "Not a bare host name: $host" }
    }

    fun encode(token: String): String {
        require(canonicalToken.matches(token)) { "Not a canonical Family Invite Token" }
        return "https://$host/join#$token"
    }

    /**
     * The canonical token in a scanned payload, or null unless it is exactly this host's join link.
     * The host is compared ignoring case; any other scheme, host, port, path, query or trailing text is refused.
     */
    fun decode(raw: String?): String? {
        val match = raw?.trim()?.let(link::matchEntire) ?: return null
        val (scannedHost, token) = match.destructured
        return token.takeIf { scannedHost.lowercase() == host }
    }

    private companion object {
        val hostPattern = Regex("^[a-z0-9.-]+$")
        val canonicalToken = Regex("^[0-9A-HJKMNP-TV-Z]{16}$")
        val link = Regex("^https://([A-Za-z0-9.-]+)/join#([0-9A-HJKMNP-TV-Z]{16})$")
    }
}
