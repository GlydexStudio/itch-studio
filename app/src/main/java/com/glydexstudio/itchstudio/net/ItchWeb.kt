package com.glydexstudio.itchstudio.net

import android.net.Uri

object ItchWeb {

    /** True only for https pages on itch.io and its subdomains. */
    fun isItchPage(uri: Uri): Boolean {
        val host = uri.host ?: return false
        return uri.scheme == "https" && (host == "itch.io" || host.endsWith(".itch.io"))
    }

    /**
     * Turns the phone's WebView user agent into a desktop one, so itch.io serves its desktop
     * layout, which includes the page editor controls. Only the platform part changes; the
     * engine and version stay the same.
     */
    fun desktopUserAgent(defaultUserAgent: String): String =
        defaultUserAgent
            .replace(Regex("\\(Linux; Android [^)]*\\)"), "(X11; Linux x86_64)")
            .replace(" Mobile", "")
}
