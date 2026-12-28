package com.glydexstudio.itchstudio.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.HttpURLConnection
import java.net.URL

object ItchConnection {

    const val SITE = "https://itch.io/"

    /** True only when Android reports a validated internet connection. */
    fun hasInternet(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Sends a real GET request to itch.io and returns the HTTP status code.
     * Blocking: call from a background thread. Throws IOException if the site cannot be reached.
     */
    fun probe(): Int {
        val connection = URL(SITE).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.instanceFollowRedirects = true
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
