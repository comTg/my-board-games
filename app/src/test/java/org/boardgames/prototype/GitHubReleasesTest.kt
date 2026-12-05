package org.boardgames.prototype

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI

class GitHubReleasesTest {
    private val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val json = """{"schema":1,"tag":"v0.1.1","versionCode":2,"size":3,"sha256":"$sha"}"""

    @Test fun manifestDeterminesOnlyTheVersionAndCannotRedirectTheApk() {
        val release = GitHubRelease.parse(json.dropLast(1) + ",\"url\":\"https://example.invalid/evil.apk\"}")
        assertEquals(2L, release.versionCode)
        assertEquals("https://github.com/comTg/my-board-games/releases/download/v0.1.1/qijian-release.apk", release.apkUri.toString())
    }

    @Test fun rejectsInvalidManifestFields() {
        for ((old, invalid) in listOf(
            "v0.1.1" to "v1.2.3/evil",
            "v0.1.1" to "v1.2.3-rc1",
            "\"schema\":1" to "\"schema\":2",
            "\"versionCode\":2" to "\"versionCode\":0",
            "\"versionCode\":2" to "\"versionCode\":2.0",
            "\"size\":3" to "\"size\":268435457",
            sha to "abc",
        )) {
            assertThrows(IllegalArgumentException::class.java) { GitHubRelease.parse(json.replace(old, invalid)) }
        }
    }

    @Test fun onlyFollowsHttpsGitHubAssetHosts() {
        for (url in listOf("https://github.com/p", "https://release-assets.githubusercontent.com/p?sig=abc", "https://objects.githubusercontent.com/p")) {
            assertTrue(url, GitHubReleases.isTrusted(URI(url)))
        }
        for (url in listOf("https://github.com.evil.invalid/p", "http://github.com/p", "https://github.com@evil.invalid/p",
            "https://user@github.com/p", "https://github.com:8443/p", "//github.com/p")) {
            assertFalse(url, GitHubReleases.isTrusted(URI(url)))
        }
    }

    @Test fun rejectsTruncatedOversizedAndTamperedApk() {
        val release = GitHubRelease.parse(json)
        val correct = "abc".toByteArray()
        val saved = ByteArrayOutputStream()
        GitHubReleases.verifyDownload(release, correct.inputStream(), saved) { }
        assertArrayEquals(correct, saved.toByteArray())
        for (invalid in listOf("ab", "abcd", "bbb")) {
            val partial = ByteArrayOutputStream()
            assertThrows(IOException::class.java) { GitHubReleases.verifyDownload(release, invalid.byteInputStream(), partial) { } }
            assertTrue(partial.size().toLong() <= release.size)
        }
    }
}
