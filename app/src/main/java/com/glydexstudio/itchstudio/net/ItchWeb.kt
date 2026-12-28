package com.glydexstudio.itchstudio.net

import android.net.Uri

object ItchWeb {

    /** True only for https pages on itch.io and its subdomains. */
    fun isItchPage(uri: Uri): Boolean {
        val host = uri.host ?: return false
        return uri.scheme == "https" && (host == "itch.io" || host.endsWith(".itch.io"))
    }

    /**
     * itch.io hides its Edit Theme control at narrow viewport widths, even when the browser
     * requests the desktop site. Keep the desktop identity for the site, then reveal the real
     * control when it is present in the signed-in page. This does not create permissions or
     * bypass itch.io's ownership checks.
     */
    fun desktopUserAgent(defaultUserAgent: String): String =
        defaultUserAgent
            .replace(Regex("\\(Linux; Android [^)]*\\)"), "(X11; Linux x86_64)")
            .replace(" Mobile", "")

    /** Reveal itch.io's own theme button when its responsive CSS hides it on a phone. */
    const val REVEAL_THEME_EDITOR_SCRIPT = """
        (function () {
            var button = document.querySelector('.edit_theme_btn');
            if (!button) return 'not-found';
            button.style.setProperty('display', 'inline-block', 'important');
            button.style.setProperty('visibility', 'visible', 'important');
            button.style.setProperty('opacity', '1', 'important');
            button.style.setProperty('pointer-events', 'auto', 'important');
            return 'ready';
        })();
    """

    /** Invoke the actual itch.io theme editor control as a phone-friendly fallback. */
    const val OPEN_THEME_EDITOR_SCRIPT = """
        (function () {
            var button = document.querySelector('.edit_theme_btn');
            if (!button) return 'not-found';
            try {
                button.click();
                return 'clicked';
            } catch (error) {
                return 'failed';
            }
        })();
    """
}
