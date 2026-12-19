package com.dparadox.vaultx.security

/**
 * Strips secrets out of text that may end up in a log, a crash report or the share
 * console: Telegram bot tokens, API keys/hashes, passwords, bearer tokens and
 * long opaque credential strings. Applied before anything is written or shown.
 */
object SecretRedactor {
    private val patterns: List<Pair<Regex, String>> = listOf(
        // Telegram bot token: 123456789:AAE... (also inside api.telegram.org/bot<token>/ URLs)
        Regex("""\b\d{6,}:[A-Za-z0-9_-]{30,}\b""") to "[redacted-bot-token]",
        // key=value / "key": "value" for known secret names
        Regex(
            """(?i)\b(api[_-]?hash|api[_-]?key|api[_-]?token|bot[_-]?token|tunnel[_-]?token|access[_-]?token|password|passwd|secret|authorization)\b(\s*[:=]\s*"?)[^\s",}]+"""
        ) to "$1$2[redacted]",
        // Bearer <token>
        Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]{12,}""") to "Bearer [redacted]",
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
