package com.dparadox.vaultx.security

/**
 * Strips secrets out of text that may end up in a log, a crash report or the share
 * console: API keys/hashes, passwords, bearer/basic credentials,
 * Google OAuth tokens and long opaque credential strings. Applied before anything
 * is written or shown.
 */
object SecretRedactor {
    private val patterns: List<Pair<Regex, String>> = listOf(
        // key=value / "key": "value" for known secret names (quoted values may contain spaces)
        Regex(
            """(?i)\b(api[_-]?hash|api[_-]?key|api[_-]?token|bot[_-]?token|tunnel[_-]?token|access[_-]?token|refresh[_-]?token|client[_-]?secret|private[_-]?key|ftp[_-]?pass|password|passwd|secret|session|code|token|authorization)\b(\s*[:=]\s*)("[^"]*"|'[^']*'|[^\s",}]+)"""
        ) to "$1$2[redacted]",
        // Bearer / Basic credentials
        Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]{12,}""") to "Bearer [redacted]",
        Regex("""(?i)\bBasic\s+[A-Za-z0-9+/=]{8,}""") to "Basic [redacted]",
        // Google OAuth access / refresh tokens
        Regex("""\bya29\.[A-Za-z0-9._-]+""") to "[redacted-google-token]",
        Regex("""\b1//[A-Za-z0-9._-]{10,}""") to "[redacted-google-token]",
        // cloudflared --token <jwt-ish>
        Regex("""--token\s+[A-Za-z0-9._~+/=-]{12,}""") to "--token [redacted]",
        // JWTs
        Regex("""\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b""") to "[redacted-jwt]",
        // long hex strings (API hashes are 32 hex chars)
        Regex("""\b[0-9a-fA-F]{32,}\b""") to "[redacted-hex]"
    )

    fun redact(text: String): String {
        var out = text
        for ((re, replacement) in patterns) out = re.replace(out, replacement)
        return out
    }
}
