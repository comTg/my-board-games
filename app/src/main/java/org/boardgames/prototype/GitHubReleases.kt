package org.boardgames.prototype

import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

private const val RELEASES = "https://github.com/comTg/my-board-games/releases"
private const val MANIFEST = "qijian-update.json"
private const val APK = "qijian-release.apk"
private const val MAX_APK_BYTES = 256L * 1024 * 1024
private const val MAX_MANIFEST_BYTES = 4096

internal data class GitHubRelease(val tag: String, val versionCode: Long, val size: Long, val sha256: String) {
    val apkUri: URI get() = URI.create("$RELEASES/download/$tag/$APK")

    companion object {
        private val tagPattern = Regex("v(0|[1-9][0-9]{0,8})(\\.(0|[1-9][0-9]{0,8})){2}")
        private val digestPattern = Regex("[0-9a-f]{64}")

        fun parse(json: String): GitHubRelease {
            val manifest = JSONObject(json)
            fun integer(key: String): Long = when (val value = manifest.get(key)) {
                is Long -> value
                is Int -> value.toLong()
                else -> throw IllegalArgumentException("Invalid $key")
            }
            val tag = manifest.getString("tag")
            val version = integer("versionCode")
            val size = integer("size")
            val digest = manifest.getString("sha256")
            require(integer("schema") == 1L && tagPattern.matches(tag))
            require(version in 1L..2_100_000_000L && size in 1..MAX_APK_BYTES && digestPattern.matches(digest))
            return GitHubRelease(tag, version, size, digest)
        }
    }
}

internal object GitHubReleases {
    private val hosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    fun isTrusted(uri: URI): Boolean = uri.scheme.equals("https", ignoreCase = true) &&
        uri.rawUserInfo == null && uri.rawFragment == null && uri.port in setOf(-1, 443) &&
        uri.host?.lowercase(Locale.ROOT) in hosts

    /** Throws [FileNotFoundException] if GitHub answers but has no such file. */
    fun <T> get(start: URI, read: (InputStream) -> T): T {
        var uri = start
        repeat(5) {
            if (!isTrusted(uri)) throw IOException("Untrusted update URL")
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.useCaches = false
                when (connection.responseCode) {
                    200 -> return connection.inputStream.use(read)
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect URL")
                        uri = uri.resolve(location)
                    }
                    404 -> throw FileNotFoundException(uri.path)
                    else -> throw IOException("GitHub download failed: ${connection.responseCode}")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    fun latest(installedVersion: Long): GitHubRelease? = get(URI.create("$RELEASES/latest/download/$MANIFEST")) { input ->
        GitHubRelease.parse(input.readText(MAX_MANIFEST_BYTES)).takeIf { it.versionCode > installedVersion }
    }

    fun download(release: GitHubRelease, output: OutputStream, checkCancelled: () -> Unit) = get(release.apkUri) { input ->
        verifyDownload(release, input, output, checkCancelled)
    }

    internal fun verifyDownload(release: GitHubRelease, input: InputStream, output: OutputStream, checkCancelled: () -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var bytes = 0L
        while (true) {
            checkCancelled()
            val count = input.read(buffer)
            if (count == -1) break
            bytes += count
            if (bytes > release.size) throw IOException("APK is larger than expected")
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (bytes != release.size || actual != release.sha256) throw IOException("APK integrity check failed")
    }
}

/** A rolling prerelease that only holds game cores, so it never counts as the latest release of the APK. */
internal object GitHubCores : CoreSource {
    override fun <T : Any> get(file: String, read: (InputStream) -> T): T? = try {
        GitHubReleases.get(URI.create("$RELEASES/download/qijian-core/$file"), read)
    } catch (_: FileNotFoundException) {
        null
    }
}
