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

        // Disables OS Autofill / Save Password prompts and detects native Moodle <select>/date pickers & login submits
        const val MOODLE_COMPAT_AND_AUTOFILL_JS = """
            (function() {
                function disableAutofillIn(root) {
                    if (!root || !root.querySelectorAll) return;
                    var forms = root.querySelectorAll('form');
                    for (var i = 0; i < forms.length; i++) {
                        forms[i].setAttribute('autocomplete', 'off');
                    }
                    var inputs = root.querySelectorAll('input');
                    for (var j = 0; j < inputs.length; j++) {
                        var inp = inputs[j];
                        var t = (inp.type || '').toLowerCase();
                        if (t === 'password') {
                            inp.setAttribute('autocomplete', 'new-password');
                        } else if (t === 'text' || t === 'email' || t === 'search') {
                            inp.setAttribute('autocomplete', 'off');
                        }
                    }
                }
                disableAutofillIn(document);
                if (window.__lfcExamCompatInstalled) return;
                window.__lfcExamCompatInstalled = true;

                try {
                    var obs = new MutationObserver(function(mutations) {
                        for (var i = 0; i < mutations.length; i++) {
                            var added = mutations[i].addedNodes;
                            for (var j = 0; j < added.length; j++) {
                                if (added[j] && added[j].nodeType === 1) {
                                    disableAutofillIn(added[j]);
                                }
                            }
                        }
                    });
                    if (document.documentElement) {
                        obs.observe(document.documentElement, { childList: true, subtree: true });
                    }
                } catch (e) {}

                var pickerTypes = { date: 1, time: 1, 'datetime-local': 1, month: 1, week: 1, color: 1 };
                function checkNativePicker(e) {
                    var el = e.target;
                    while (el && el !== document) {
                        var tag = (el.tagName || '').toUpperCase();
                        if (tag === 'SELECT') {
                            if (window.LfcExamBridge) window.LfcExamBridge.onNativeWebPickerOpened();
                            return;
                        }
                        if (tag === 'INPUT' && pickerTypes[(el.type || '').toLowerCase()]) {
                            if (window.LfcExamBridge) window.LfcExamBridge.onNativeWebPickerOpened();
                            return;
                        }
                        el = el.parentNode;
                    }
                }
                document.addEventListener('pointerdown', checkNativePicker, true);
                document.addEventListener('touchstart', checkNativePicker, true);
                document.addEventListener('click', checkNativePicker, true);

                document.addEventListener('submit', function() {
                    if (window.LfcExamBridge) window.LfcExamBridge.onFormSubmitted();
                }, true);
            })();
        """
    }
}
