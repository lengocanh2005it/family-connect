package com.familyconnect.app.ui.family.invite

/**
 * Extracts the invite token from an https app link (`https://<host>/join#TOKEN`),
 * a custom-scheme link (`familyconnect://join#TOKEN`), a `?token=`/`?code=` query
 * fallback, or a raw QR/typed token. Returns the canonical token or null.
 */
internal fun parseInviteToken(input: String?): String? {
    val raw = input?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val beforeFragment = raw.substringBefore('#')
    val fragment = raw.substringAfter('#', "")
        .substringBefore('&').substringBefore('/').substringBefore('?')
    val candidate = when {
        fragment.isNotEmpty() -> fragment
        '?' in beforeFragment -> queryToken(beforeFragment)
        "://" in raw -> null
        else -> raw
    } ?: return null
    return normalizeInviteToken(candidate)
}

/** Same normalisation as typed entry: strip separators, upper-case, map O→0 and I/L→1. */
internal fun normalizeInviteToken(raw: String): String? {
    val canonical = raw.trim().replace("-", "").replace(" ", "").uppercase()
        .replace('O', '0').replace('I', '1').replace('L', '1')
    return canonical.takeIf { canonicalInviteToken.matches(it) }
}

private fun queryToken(beforeFragment: String): String? =
    beforeFragment.substringAfter('?', "").split('&').firstNotNullOfOrNull { pair ->
        val key = pair.substringBefore('=').lowercase()
        if (key == "token" || key == "code") pair.substringAfter('=', "") else null
    }?.takeIf { it.isNotEmpty() }
