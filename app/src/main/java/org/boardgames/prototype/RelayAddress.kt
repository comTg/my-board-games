package org.boardgames.prototype

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/** A user-configured iroh endpoint, never taken from a game or diagnostic invitation. */
internal fun parseRelayAddress(raw: String): String? {
    val value = raw.trim()
    if (value.length !in 1..512) return null
    val uri = try { URI(value) } catch (_: URISyntaxException) { return null }
    val host = uri.host ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        uri.rawQuery != null || uri.rawFragment != null || uri.rawPath !in setOf("", "/") ||
        uri.rawAuthority.endsWith(':') || (uri.port != -1 && uri.port !in 1..65535)) return null
    // Normalize the default port and trailing slash, which iroh's URL parser also normalizes.
    val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
    return "https://${host.lowercase(Locale.ROOT)}$port"
}
