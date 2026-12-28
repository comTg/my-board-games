package org.boardgames.prototype

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.URLConnection
import java.util.Locale

/**
 * Any place that serves the published files. Nothing it says is trusted: a game core has to carry the signature of the
 * release key, and an APK that of the installed app. Everything is null if the source answers but does not have it.
 */
internal interface UpdateSource {
    /** A file of the game core channel. */
    fun <T : Any> get(file: String, read: (InputStream) -> T): T?
    /** The newest APK this source knows. */
    fun release(): GitHubRelease?
    fun <T : Any> apk(release: GitHubRelease, read: (InputStream) -> T): T?
}

/** A copy of the published files on the home network. */
internal class CoreMirror(val address: String, private val open: (URL) -> URLConnection = URL::openConnection) : UpdateSource {
    override fun release() = get(GitHubRelease.MANIFEST, GitHubRelease::read)
    override fun <T : Any> apk(release: GitHubRelease, read: (InputStream) -> T) = get("qijian-${release.versionCode}.apk", read)

    override fun <T : Any> get(file: String, read: (InputStream) -> T): T? {
        val connection = open(URI.create("$address/$file").toURL()) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3_000
            connection.readTimeout = 10_000
            connection.useCaches = false
            return when (connection.responseCode) {
                200 -> connection.inputStream.use(read)
                404 -> null
                else -> throw IOException("Update server failed: ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Plain HTTP is only for private IPv4 addresses, including Tailscale's; anything else has to be HTTPS. */
        fun parse(raw: String): String? {
            val text = raw.trim()
            if (text.length !in 1..256) return null
            val uri = try {
                URI(if ("://" in text) text else "http://$text")
            } catch (_: URISyntaxException) {
                return null
            }
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            val scheme = uri.scheme.lowercase(Locale.ROOT)
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
                uri.rawPath !in setOf("", "/") || (uri.port != -1 && uri.port !in 1..65535)) return null
            if (scheme != "https" && !(scheme == "http" && isPrivate(host))) return null
            return "$scheme://$host" + if (uri.port == -1) "" else ":${uri.port}"
        }

        private fun isPrivate(host: String): Boolean {
            val parts = host.split('.').map { part ->
                part.toIntOrNull()?.takeIf { it in 0..255 && it.toString() == part } ?: return false
            }
            if (parts.size != 4) return false
            val (a, b) = parts
            return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127)
        }
    }
}

internal fun InputStream.readText(limit: Int): String {
    val text = ByteArrayOutputStream()
    val buffer = ByteArray(1024)
    while (true) {
        val count = read(buffer)
        if (count == -1) return text.toString("UTF-8")
        if (text.size() + count > limit) throw IOException("Update manifest is too large")
        text.write(buffer, 0, count)
    }
}
