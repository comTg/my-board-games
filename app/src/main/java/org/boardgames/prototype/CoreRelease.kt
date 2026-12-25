package org.boardgames.prototype

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import org.json.JSONObject

private const val MAX_CORE_BYTES = 32L * 1024 * 1024
private val digestPattern = Regex("[0-9a-f]{64}")
private val versionPattern = Regex("[0-9]{1,9}(\\.[0-9]{1,9}){2}")

/** One published game core. [envelope] is the signed text it came from, so it can be checked again after a restart. */
internal data class CoreRelease(
    val versionCode: Int, val versionName: String, val size: Long, val sha256: String, val envelope: String,
) {
    val file get() = "qijian-core-$versionCode.jar"
}

/** Accepts only what the release workflow signed for exactly this shell. */
internal class CoreVerifier(publicKey: String, private val host: String) {
    private val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKey.bytes()))
    val manifest = "qijian-core-$host.json"

    /** Throws unless the text is genuine, well formed and made for this shell. */
    fun open(envelope: String): CoreRelease {
        val outer = JSONObject(envelope)
        val release = outer.getString("release")
        val genuine = Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(release.toByteArray())
            verify(outer.getString("signature").bytes())
        }
        if (!genuine) throw GeneralSecurityException("Game core is not signed by the release key")
        val inner = JSONObject(release)
        require(inner.getInt("schema") == 1 && inner.getString("host") == host) { "Game core is for another shell" }
        return CoreRelease(inner.getInt("versionCode"), inner.getString("versionName"),
            inner.getLong("size"), inner.getString("sha256"), envelope).also {
            require(it.versionCode in 1..2_100_000_000 && versionPattern.matches(it.versionName))
            require(it.size in 1..MAX_CORE_BYTES && digestPattern.matches(it.sha256))
        }
    }

    private fun String.bytes(): ByteArray {
        require(length % 2 == 0)
        return ByteArray(length / 2) { substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }
}
