package org.boardgames.prototype

import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dalvik.system.DexClassLoader
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.boardgames.prototype.host.QijianCore

internal class UnusableCore(cause: Exception) : IOException(cause)

/** Runs the newest game core that can be trusted: a downloaded one, or the one that came with the APK. */
internal class CoreHost(private val app: Application) {
    private val verifier = CoreVerifier(BuildConfig.CORE_KEY, BuildConfig.CORE_HOST)
    private val shelf = CoreShelf(File(app.filesDir, "cores"), BuildConfig.VERSION_CODE, verifier)
    /** The downloaded core that is running, or null for the built-in one. */
    private val release: CoreRelease?
    val core: QijianCore
    val versionCode get() = release?.versionCode ?: BuildConfig.VERSION_CODE
    val versionName get() = release?.versionName ?: BuildConfig.VERSION_NAME
    /** Version of a newer core that waits for the next start. */
    var ready by mutableStateOf<String?>(null)
        private set
    private var settled = false

    init {
        var started: Pair<CoreRelease, QijianCore>? = null
        for (candidate in shelf.installed()) {
            shelf.starting(candidate.versionCode)
            try {
                started = candidate to load(shelf.jar(candidate))
                break
            } catch (failure: Exception) {
                reject(candidate, failure)
            } catch (failure: LinkageError) {
                reject(candidate, failure)
            }
        }
        release = started?.first
        core = started?.second ?: load(builtin())
        Log.i(TAG, "Game core $versionName, ${if (release == null) "built in" else "downloaded"}")
    }

    private fun reject(candidate: CoreRelease, failure: Throwable) {
        Log.w(TAG, "Game core ${candidate.versionName} does not start", failure)
        shelf.reject(candidate.versionCode)
    }

    // Android 7 insists on a folder for compiled code; later versions ignore it.
    private fun load(jar: File) = DexClassLoader(jar.path, jar.parent, null, app.classLoader)
        .loadClass(QijianCore.ENTRY).getConstructor(Application::class.java).newInstance(app) as QijianCore

    /** The copy is named after this installation of the APK, because a newer shell must never meet an older core. */
    private fun builtin(): File {
        val jar = File(app.codeCacheDir, "core-${app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime}.jar")
        if (!jar.isFile) {
            app.codeCacheDir.listFiles()?.filter { it.name.startsWith("core") }?.forEach { it.delete() }
            val partial = File(app.codeCacheDir, "core.partial")
            app.assets.open("core.jar").use { input -> CoreShelf.writeReadOnly(partial) { input.copyTo(it) } }
            if (!partial.renameTo(jar)) throw IOException("Cannot unpack the built-in game core")
        }
        return jar
    }

    fun shown() {
        if (!settled) release?.let { shelf.starting(it.versionCode) }
    }

    fun hidden() {
        if (!settled) shelf.left()
    }

    fun settle() {
        if (settled) return
        settled = true
        release?.let { shelf.settled(it.versionCode) }
    }

    /**
     * Blocking. Installs what the source has if it is newer; null if there is nothing new for this shell.
     * Throws [UnusableCore] if the source could be reached but did not deliver.
     */
    fun fetch(source: CoreSource, checkCancelled: () -> Unit): CoreRelease? {
        val envelope = source.get(verifier.manifest) { it.readText(MAX_ENVELOPE_BYTES) } ?: return null
        try {
            val latest = verifier.open(envelope)
            if (!shelf.wants(latest)) return null
            source.get(latest.file) { shelf.install(latest, it, checkCancelled) } ?: throw IOException("Missing ${latest.file}")
            return latest
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw UnusableCore(failure)
        }
    }

    fun announce(latest: CoreRelease) { ready = latest.versionName }

    private companion object {
        const val TAG = "QijianCore"
        const val MAX_ENVELOPE_BYTES = 4096
    }
}
