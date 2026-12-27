package top.mitmachim.webview

import java.util.Locale

object UrlPolicy {
    const val HOME_URL = "https://mitmachim.top/"
    const val ALLOWED_ROOT_DOMAIN = "mitmachim.top"

    private val HOST_PATTERN = Regex("^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*$")

    enum class LinkDecision {
        ALLOW_INTERNAL,
        OPEN_EXTERNAL_OR_BLOCK,
        BLOCK_WITH_NOTICE,
        BLOCK_SILENTLY
    }

    fun extractScheme(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return null
        return trimmed.substring(0, colonIdx).lowercase(Locale.ROOT)
    }

    fun isHttpOrHttps(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    /**
     * Strictly parses the host from an http:// or https:// URL without falling for
     * userinfo spoofing (https://mitmachim.top@evil.com), backslashes, or bad ports.
     */
    fun extractHost(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null

        val scheme = trimmed.substring(0, schemeEnd).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null

        val afterScheme = trimmed.substring(schemeEnd + 3)
        if (afterScheme.isEmpty()) return null

        var authorityEnd = afterScheme.length
        for (i in afterScheme.indices) {
            val ch = afterScheme[i]
            if (ch == '/' || ch == '?' || ch == '#' || ch == '\\') {
                authorityEnd = i
                break
            }
        }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isEmpty()) return null
        if (authority.contains('@')) return null
        if (authority.any { it.isWhitespace() || it.code < 0x20 }) return null

        // Disallow backslash immediately after authority only if used as scheme/host confusion
        if (authorityEnd < afterScheme.length && afterScheme[authorityEnd] == '\\') {
            return null
        }

        // Reject IPv6 literals (not expected for mitmachim.top)
        if (authority.startsWith("[")) return null

        val hostPart: String
        val colonIdx = authority.indexOf(':')
        if (colonIdx >= 0) {
            if (authority.indexOf(':', colonIdx + 1) >= 0) return null
            val portStr = authority.substring(colonIdx + 1)
            val port = portStr.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            hostPart = authority.substring(0, colonIdx)
        } else {
            hostPart = authority
        }

        var normalized = hostPart.lowercase(Locale.ROOT)
        if (normalized.endsWith('.')) {
            normalized = normalized.dropLast(1)
        }
        if (normalized.isEmpty()) return null
        if (!HOST_PATTERN.matches(normalized)) return null
        return normalized
    }

    fun isAllowedUrl(rawUrl: String?): Boolean {
        val host = extractHost(rawUrl) ?: return false
        return host == ALLOWED_ROOT_DOMAIN || host.endsWith(".$ALLOWED_ROOT_DOMAIN")
    }

    fun upgradeToHttpsIfInternal(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.lowercase(Locale.ROOT).startsWith("http://") && isAllowedUrl(trimmed)) {
            return "https://" + trimmed.substring(7)
        }
        return trimmed
    }

    fun decideNavigation(rawUrl: String?, isMainFrame: Boolean): LinkDecision {
        if (rawUrl.isNullOrBlank()) return LinkDecision.BLOCK_SILENTLY
        val trimmed = rawUrl.trim()
        if (trimmed.equals("about:blank", ignoreCase = true)) {
            return LinkDecision.ALLOW_INTERNAL
        }
        if (isAllowedUrl(trimmed)) {
            return LinkDecision.ALLOW_INTERNAL
        }
        if (!isMainFrame) {
            return LinkDecision.BLOCK_SILENTLY
        }
        if (isHttpOrHttps(trimmed)) {
            return LinkDecision.OPEN_EXTERNAL_OR_BLOCK
        }
        return if (extractScheme(trimmed) == "javascript") {
            LinkDecision.BLOCK_SILENTLY
        } else {
            LinkDecision.BLOCK_WITH_NOTICE
        }
    }
}
