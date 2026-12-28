package com.glydexstudio.itchstudio.net

import com.glydexstudio.itchstudio.data.Project
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/** An error with a message that is safe to show. It never contains the API key. */
class ItchApiException(message: String) : Exception(message)

data class CredentialsInfo(val type: String, val scopes: List<String>?)

data class Profile(val id: Long, val username: String, val displayName: String?, val url: String?)

/**
 * Client for the documented itch.io server-side API (https://api.itch.io).
 * The key is sent only in the Authorization header. It never appears in a URL, so it cannot
 * end up in browser history or in an error message.
 *
 * Endpoints used here are the documented read endpoints: /credentials/info, /profile, and
 * /profile/games. The documented API has no endpoints for creating or editing projects, uploads,
 * or devlogs, so this client does not call any.
 */
class ItchApi(private val apiKey: String) {

    companion object {
        private const val BASE = "https://api.itch.io"
    }

    fun credentialsInfo(): CredentialsInfo = readable {
        val json = get("/credentials/info")
        CredentialsInfo(
            type = json.optString("type", "unknown"),
            scopes = json.optJSONArray("scopes")?.let { arr ->
                (0 until arr.length()).map { arr.getString(it) }
            }
        )
    }

    fun profile(): Profile = readable {
        val user = get("/profile").getJSONObject("user")
        Profile(
            id = user.getLong("id"),
            username = user.optString("username", ""),
            displayName = user.stringOrNull("display_name"),
            url = user.stringOrNull("url")
        )
    }

    fun games(): List<Project> = readable {
        val list = get("/profile/games").getJSONArray("games")
        (0 until list.length()).map { parseGame(list.getJSONObject(it)) }
    }

    // ---------- HTTP ----------

    private fun get(path: String): JSONObject {
        val (status, body) = try {
            fetch(path)
        } catch (e: IOException) {
            throw ItchApiException("Could not reach api.itch.io. Check the connection and try again.")
        }
        return when (status) {
            in 200..299 -> parseBody(body)
            401 -> throw ItchApiException("itch.io did not accept this API key. It may have been revoked.")
            403 -> throw ItchApiException("This API key cannot read that information.")
            404 -> throw ItchApiException("itch.io could not find that item.")
            429 -> throw ItchApiException("itch.io is limiting requests right now. Wait a few minutes and try again.")
            in 500..599 -> throw ItchApiException("itch.io had a server problem (HTTP $status). Try again later.")
            else -> throw ItchApiException("itch.io returned an unexpected answer (HTTP $status).")
        }
    }

    private fun fetch(path: String): Pair<Int, String> {
        val connection = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return status to body
        } finally {
            connection.disconnect()
        }
    }

    private fun parseBody(body: String): JSONObject {
        val json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw ItchApiException("itch.io sent a response this app could not read.")
        }
        json.optJSONArray("errors")?.let { errors ->
            val text = (0 until errors.length()).joinToString("; ") { errors.getString(it) }
            if (text.isNotBlank()) throw ItchApiException("itch.io reported: $text")
        }
        return json
    }

    /** Converts JSON shape problems into a readable message instead of a raw parser error. */
    private inline fun <T> readable(block: () -> T): T = try {
        block()
    } catch (e: JSONException) {
        throw ItchApiException("itch.io sent a response this app could not read.")
    }

    // ---------- Parsing ----------

    private fun parseGame(o: JSONObject): Project = Project(
        id = o.getLong("id"),
        title = o.optString("title", "Untitled"),
        url = o.optString("url", ""),
        coverUrl = o.stringOrNull("cover_url"),
        projectType = o.stringOrNull("type"),
        classification = o.stringOrNull("classification"),
        published = o.optBoolean("published", false),
        publishedAt = isoToMillis(o.stringOrNull("published_at")),
        createdAt = isoToMillis(o.stringOrNull("created_at")),
        viewsCount = o.longOrNull("views_count"),
        downloadsCount = o.longOrNull("downloads_count"),
        purchasesCount = o.longOrNull("purchases_count"),
        shortText = o.stringOrNull("short_text"),
        platforms = platformsOf(o.optJSONArray("traits")),
        earnings = earningsOf(o.optJSONArray("earnings"))
    )
}

private fun JSONObject.stringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

private fun JSONObject.longOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) getLong(key) else null

/** Dates are RFC 3339 in UTC, for example 2013-03-03T23:02:14Z. */
private fun isoToMillis(text: String?): Long? =
    text?.let {
        try {
            Instant.parse(it).toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

private fun platformsOf(traits: JSONArray?): String? {
    if (traits == null) return null
    val names = (0 until traits.length()).mapNotNull { platformName(traits.getString(it)) }
    return names.takeIf { it.isNotEmpty() }?.joinToString(", ")
}

private fun platformName(trait: String): String? = when (trait) {
    "p_windows" -> "Windows"
    "p_linux" -> "Linux"
    "p_osx" -> "macOS"
    "p_android" -> "Android"
    else -> null
}

/** Null when the field is absent. "None yet" when itch.io sends an empty list. */
private fun earningsOf(earnings: JSONArray?): String? {
    if (earnings == null) return null
    if (earnings.length() == 0) return "None yet"
    val parts = (0 until earnings.length()).mapNotNull { i ->
        earnings.optJSONObject(i)?.stringOrNull("amount_formatted")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
}
