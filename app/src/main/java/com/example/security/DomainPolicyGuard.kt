package com.example.security

import android.net.Uri

class DomainPolicyGuard(
    startUrl: String,
    allowedDomainsCsv: String,
    private val lockEnabled: Boolean
) {
    private val shortenerHosts = setOf("s.id", "bit.ly", "tinyurl.com", "t.co", "rb.gy", "cutt.ly")
    private val initialHost: String = extractHost(startUrl)
    private val extraAllowedHosts: Set<String> = allowedDomainsCsv
        .split(",", ";", "\n", " ")
        .mapNotNull { raw ->
            val cleaned = raw.trim().lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
            cleaned.takeIf { it.isNotBlank() }
        }
        .toSet()

    @Volatile
    var lockedTargetHost: String? = if (initialHost.isNotBlank() && initialHost !in shortenerHosts) {
        initialHost
    } else {
        null
    }
        private set

    fun evaluateNavigation(rawUrl: String): Decision {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return Decision.Block("URL kosong tidak diizinkan.")
        if (trimmed == "about:blank") return Decision.Allow

        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
            ?: return Decision.Block("Format tautan tidak valid.")

        val scheme = uri.scheme?.lowercase() ?: ""
        if (scheme != "http" && scheme != "https") {
            return Decision.Block("Skema tautan eksternal ($scheme://) diblokir saat ujian.")
        }

        val host = uri.host?.lowercase()?.removePrefix("www.") ?: ""
        if (host.isBlank()) return Decision.Block("Domain tujuan tidak valid.")

        // Capture resolved Moodle host right after URL shortener redirect (e.g., s.id/link_edu -> moodle.school.id)
        if (lockedTargetHost == null && host !in shortenerHosts) {
            lockedTargetHost = host
            return Decision.AllowAndCapturedHost(host)
        }

        if (!lockEnabled) return Decision.Allow

        if (host in shortenerHosts && host == initialHost) {
            return Decision.Allow
        }

        val target = lockedTargetHost
        if (target != null && matchesHostOrSubdomain(host, target)) {
            return Decision.Allow
        }

        if (extraAllowedHosts.any { matchesHostOrSubdomain(host, it) }) {
            return Decision.Allow
        }

        return Decision.Block("Domain luar ($host) diblokir. Hanya domain ujian Moodle yang diizinkan.")
    }

    private fun matchesHostOrSubdomain(candidate: String, allowed: String): Boolean {
        val cleanAllowed = allowed.removePrefix("www.")
        return candidate == cleanAllowed || candidate.endsWith(".$cleanAllowed")
    }

    private fun extractHost(url: String): String {
        return runCatching {
            Uri.parse(url).host?.lowercase()?.removePrefix("www.") ?: ""
        }.getOrDefault("")
    }

    sealed interface Decision {
        data object Allow : Decision
        data class AllowAndCapturedHost(val host: String) : Decision
        data class Block(val reason: String) : Decision
    }

    companion object {
        // Injects strict copy/paste/selection lock while allowing normal typing in Moodle form inputs
        const val ANTI_COPY_PASTE_JS = """
            (function() {
                if (window.__examGuardHardened) return;
                window.__examGuardHardened = true;
                var style = document.createElement('style');
                style.innerHTML = '* { -webkit-touch-callout: none !important; -webkit-user-select: none !important; user-select: none !important; } ' +
                                  'input, textarea, [contenteditable="true"] { -webkit-user-select: text !important; user-select: text !important; }';
                (document.head || document.documentElement).appendChild(style);
                var blockEvent = function(e) {
                    e.preventDefault();
                    e.stopPropagation();
                    return false;
                };
                document.addEventListener('copy', blockEvent, true);
                document.addEventListener('cut', blockEvent, true);
                document.addEventListener('paste', blockEvent, true);
                document.addEventListener('contextmenu', blockEvent, true);
                document.addEventListener('dragstart', blockEvent, true);
            })();
        """
    }
}
