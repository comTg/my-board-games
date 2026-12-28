package org.boardgames.prototype

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Downloaded game cores and which of them may run. It works on plain files, so every bad ending can be unit-tested.
 *
 * A core is on trial until its screen has settled once. If the process dies before that, the next start goes back to
 * the core before it and never tries this version again. A core that has proven itself may still crash later on, so the
 * proven one before it stays around, and dying on screen three times in a row ends the same way.
 */
internal class CoreShelf(private val dir: File, private val builtin: Int, private val verifier: CoreVerifier) {
    private data class State(
        val good: Int = 0, val previous: Int = 0, val starting: Int = 0, val failures: Int = 0,
        val rejected: Set<Int> = emptySet(),
    )

    private val stateFile = File(dir, "state.json")
    private var state = try {
        val json = JSONObject(stateFile.readText())
        val rejected = json.getJSONArray("rejected")
        State(json.getInt("good"), json.optInt("previous"), json.getInt("starting"), json.getInt("failures"),
            (0 until rejected.length()).mapTo(mutableSetOf(), rejected::getInt))
    } catch (_: Exception) {
        State()
    }
    private var settled = false

    init {
        dir.mkdirs()
        dir.listFiles()?.filter { it.name.startsWith(PARTIAL) }?.forEach { it.deleteRecursively() }
        // The last process died with its core on screen. Being put in the background is not a failure; see left().
        val last = state.starting
        if (last != 0) {
            save(state.copy(starting = 0, failures = state.failures + 1))
            if (state.failures >= if (last == state.good) GOOD_CHANCES else 1) reject(last)
        }
    }

    /** Intact cores this shell may run instead of its built-in one, newest first. Everything else is removed. */
    @Synchronized
    fun installed(): List<CoreRelease> = dir.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { folder ->
        val release = try {
            verifier.open(File(folder, RELEASE).readText()).takeIf {
                val jar = File(folder, CORE)
                it.versionCode.toString() == folder.name && it.versionCode > builtin && it.versionCode !in state.rejected &&
                    jar.length() == it.size && jar.inputStream().use(::sha256) == it.sha256
            }
        } catch (_: Exception) {
            null
        }
        if (release == null) folder.deleteRecursively()
        release
    }.sortedByDescending { it.versionCode }

    fun jar(release: CoreRelease) = File(File(dir, release.versionCode.toString()), CORE)

    @Synchronized
    fun wants(release: CoreRelease): Boolean = release.versionCode !in state.rejected &&
        release.versionCode > maxOf(builtin, stored().maxOrNull() ?: 0)

    /** Android may write its own leftovers of a removed core back, so only a complete one counts. */
    private fun stored() = dir.list().orEmpty().mapNotNull(String::toIntOrNull).filter { File(dir, "$it/$RELEASE").isFile }

    /** Stores a download only if it is byte for byte what was signed. */
    fun install(release: CoreRelease, input: InputStream, checkCancelled: () -> Unit = {}) {
        val partial = File(dir, PARTIAL + release.versionCode)
        partial.deleteRecursively()
        try {
            if (!partial.mkdirs()) throw IOException("Cannot store the game core")
            val digest = writeReadOnly(File(partial, CORE)) { copy(input, it, release.size, checkCancelled) }
            if (digest != release.sha256) throw IOException("Game core integrity check failed")
            File(partial, RELEASE).writeText(release.envelope)
            synchronized(this) {
                if (wants(release) && !partial.renameTo(File(dir, release.versionCode.toString()))) {
                    throw IOException("Cannot store the game core")
                }
            }
        } finally {
            partial.deleteRecursively()
        }
    }

    /** Call before any code of this core runs, and whenever it comes back on screen. */
    @Synchronized
    fun starting(version: Int) {
        if (state.starting != version) save(state.copy(starting = version))
    }

    /** The player went elsewhere. That ends a row of failures, unless it was too soon to say anything about the core. */
    @Synchronized
    fun left() {
        if (state.starting != 0) save(state.copy(starting = 0, failures = if (settled) 0 else state.failures))
    }

    /** This core works, at least up to here. Of the ones before it, only the last proven one is still needed. */
    @Synchronized
    fun settled(version: Int) {
        if (settled) return
        settled = true
        if (version != state.good) save(state.copy(good = version, previous = state.good, failures = 0))
        dir.listFiles()?.filter { (it.name.toIntOrNull() ?: version) < version && it.name != state.previous.toString() }
            ?.forEach { it.deleteRecursively() }
    }

    @Synchronized
    fun reject(version: Int) {
        val next = if (version == state.good) state.copy(good = state.previous, previous = 0) else state
        save(next.copy(starting = 0, failures = 0, rejected = state.rejected + version))
        File(dir, version.toString()).deleteRecursively()
    }

    private fun save(next: State) {
        state = next.copy(rejected = next.rejected.filterTo(mutableSetOf()) { it > builtin })
        val partial = File(dir, "$PARTIAL-state")
        partial.outputStream().use {
            it.write(JSONObject().put("good", state.good).put("previous", state.previous).put("starting", state.starting)
                .put("failures", state.failures).put("rejected", JSONArray(state.rejected)).toString().toByteArray())
            // Writing this may be the last thing the process gets to do.
            it.fd.sync()
        }
        // Android replaces the old file in one step; Windows, where the tests also run, needs it gone first.
        if (!partial.renameTo(stateFile) && !(stateFile.delete() && partial.renameTo(stateFile))) {
            throw IOException("Cannot save the state of the game cores")
        }
    }

    companion object {
        private const val PARTIAL = "partial"
        private const val RELEASE = "release.json"
        private const val CORE = "core.jar"
        private const val GOOD_CHANCES = 3

        /** Android 14+ refuses to run writable code, so the file is locked before its first byte is written. */
        fun <T> writeReadOnly(file: File, write: (OutputStream) -> T): T = file.outputStream().use {
            if (!file.setReadOnly()) throw IOException("Cannot lock ${file.name}")
            write(it)
        }

        private fun sha256(input: InputStream) = copy(input, null, Long.MAX_VALUE) {}

        private fun copy(input: InputStream, output: OutputStream?, limit: Long, checkCancelled: () -> Unit): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var bytes = 0L
            while (true) {
                checkCancelled()
                val count = input.read(buffer)
                if (count == -1) break
                bytes += count
                if (bytes > limit) throw IOException("Game core is larger than announced")
                digest.update(buffer, 0, count)
                output?.write(buffer, 0, count)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
