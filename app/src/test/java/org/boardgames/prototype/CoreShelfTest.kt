package org.boardgames.prototype

import java.io.File
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoreShelfTest {
    @get:Rule val temporary = TemporaryFolder()

    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val verifier = CoreVerifier(keys.public.encoded.hex(), HOST)

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun jar(version: Int) = "core $version".toByteArray()

    private fun envelope(version: Int, host: String = HOST, signer: java.security.PrivateKey = keys.private): String {
        val jar = jar(version)
        val release = JSONObject().put("schema", 1).put("host", host).put("versionCode", version)
            .put("versionName", "0.1.$version").put("size", jar.size)
            .put("sha256", MessageDigest.getInstance("SHA-256").digest(jar).hex()).toString()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signer)
            update(release.toByteArray())
            sign()
        }
        return JSONObject().put("release", release).put("signature", signature.hex()).toString()
    }

    /** Every call stands for a new process on the same device. */
    private fun shelf(builtin: Int = 5) = CoreShelf(File(temporary.root, "cores"), builtin, verifier)
    private fun CoreShelf.add(version: Int) = install(verifier.open(envelope(version)), jar(version).inputStream())
    private fun CoreShelf.versions() = installed().map { it.versionCode }

    @Test fun acceptsOnlyTheReleaseKeyAndThisShell() {
        assertEquals("0.1.6", verifier.open(envelope(6)).versionName)
        val stranger = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair().private
        assertThrows(Exception::class.java) { verifier.open(envelope(6, signer = stranger)) }
        assertThrows(Exception::class.java) { verifier.open(envelope(6, host = "000000000000")) }
        assertThrows(Exception::class.java) { verifier.open(envelope(6).replace("0.1.6", "0.1.7")) }
        assertThrows(Exception::class.java) { verifier.open("{}") }
    }

    @Test fun installsReadOnlyAndPrefersTheNewest() {
        val shelf = shelf()
        shelf.add(6)
        shelf.add(7)
        assertEquals(listOf(7, 6), shelf().versions())
        val jar = shelf.jar(shelf.installed().first())
        assertEquals("core 7", jar.readText())
        assertFalse(jar.canWrite())
    }

    @Test fun neverGoesBackToAnOlderVersion() {
        val shelf = shelf()
        assertFalse(shelf.wants(verifier.open(envelope(5))))
        shelf.add(7)
        assertFalse(shelf.wants(verifier.open(envelope(6))))
        assertFalse(shelf.wants(verifier.open(envelope(7))))
        assertTrue(shelf.wants(verifier.open(envelope(8))))
    }

    @Test fun refusesDamagedDownloads() {
        val shelf = shelf()
        val release = verifier.open(envelope(6))
        assertThrows(IOException::class.java) { shelf.install(release, "core".byteInputStream()) }
        assertThrows(IOException::class.java) { shelf.install(release, "core 9".byteInputStream()) }
        assertThrows(IOException::class.java) { shelf.install(release, "core 6 and more".byteInputStream()) }
        assertTrue(shelf().versions().isEmpty())
        assertTrue(shelf.wants(release))
    }

    @Test fun aCoreDamagedOnDiskIsRemovedAndCanBeFetchedAgain() {
        val shelf = shelf()
        shelf.add(6)
        shelf.jar(shelf.installed().single()).run { setWritable(true); writeText("core X") }
        assertTrue(shelf().versions().isEmpty())
        assertTrue(shelf().wants(verifier.open(envelope(6))))
    }

    @Test fun aNewCoreThatDiesGivesWayToTheOneBefore() {
        shelf().run { add(6); starting(6); settled(6) }
        shelf().run { add(7); starting(7) }
        // The process died here, before settled().
        val next = shelf()
        assertEquals(listOf(6), next.versions())
        assertFalse(next.wants(verifier.open(envelope(7))))
        assertTrue(next.wants(verifier.open(envelope(8))))
        assertFalse(shelf().wants(verifier.open(envelope(7))))
    }

    @Test fun leavingBeforeItSettlesIsNotAFailure() {
        repeat(5) {
            shelf().run {
                if (versions().isEmpty()) add(6)
                starting(6)
                left()
            }
        }
        assertEquals(listOf(6), shelf().versions())
    }

    @Test fun aProvenCoreGetsThreeChances() {
        shelf().run { add(6); starting(6); settled(6) }
        repeat(2) { shelf().starting(6) }
        assertEquals(listOf(6), shelf().run { starting(6); versions() })
        assertTrue(shelf().versions().isEmpty())
    }

    @Test fun oneGoodStartClearsEarlierFailures() {
        shelf().run { add(6); starting(6); settled(6) }
        repeat(4) {
            shelf().starting(6)
            shelf().run { starting(6); settled(6) }
        }
        assertEquals(listOf(6), shelf().versions())
    }

    @Test fun olderCoresGoOnceANewOneIsProven() {
        shelf().run { add(6); starting(6); settled(6); add(7) }
        shelf().run {
            assertEquals(listOf(7, 6), versions())
            starting(7)
            settled(7)
            assertEquals(listOf(7), versions())
        }
    }

    @Test fun aNewerApkMakesOldDownloadsObsolete() {
        shelf().run { add(6); add(7) }
        assertTrue(shelf(builtin = 7).versions().isEmpty())
        assertTrue(shelf(builtin = 7).wants(verifier.open(envelope(8))))
    }

    @Test fun leftoversOfARemovedCoreDoNotCount() {
        val shelf = shelf()
        File(temporary.root, "cores/6/oat").mkdirs()
        assertTrue(shelf.wants(verifier.open(envelope(6))))
        assertTrue(shelf().versions().isEmpty())
        assertFalse(File(temporary.root, "cores/6").exists())
    }

    @Test fun survivesABrokenStateFile() {
        shelf().run { add(6); starting(6); settled(6) }
        File(temporary.root, "cores/state.json").writeText("{")
        assertEquals(listOf(6), shelf().versions())
    }

    private companion object { const val HOST = "0123456789ab" }
}
