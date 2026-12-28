package org.boardgames.prototype

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.boardgames.prototype.host.AppUpdates
import org.boardgames.prototype.host.UpdatePhase

class UpdateFileProvider : FileProvider()

/** GitHub has the last word on APKs. The mirror helps out between its answers, and whenever it is out of reach. */
internal fun newestApk(github: GitHubRelease?, others: List<GitHubRelease?>, installed: Int): GitHubRelease? =
    (github ?: others.filterNotNull().maxByOrNull { it.versionCode })?.takeIf { it.versionCode > installed }

/**
 * What a check without anything new means. Everything is up to date only if someone knew both the game content and the
 * APK. Away from home the mirror is simply out of reach, but a source that answers has to deliver.
 */
internal fun verdict(before: UpdatePhase, online: Boolean, ready: Boolean, content: List<Result<*>>, apkKnown: Boolean) = when {
    !ready && content.any { it.exceptionOrNull() is UnusableCore } -> UpdatePhase.ERROR
    apkKnown && content.any { it.isSuccess } -> UpdatePhase.CURRENT
    online -> UpdatePhase.ERROR
    else -> before
}

internal class ReleaseUpdater(private val app: Application) : AndroidViewModel(app), AppUpdates {
    private val coreHost = (app as QijianApplication).coreHost
    private val prefs = app.getSharedPreferences("updates-v1", 0)
    override val installedVersion get() = coreHost.versionName
    override val readyContent get() = coreHost.ready
    override var server by mutableStateOf(prefs.getString(SERVER, null)?.let(CoreMirror::parse))
        private set
    override var foundServer by mutableStateOf<String?>(null)
        private set
    override var phase by mutableStateOf(UpdatePhase.IDLE)
        private set
    private var release by mutableStateOf<GitHubRelease?>(null)
    override val newVersion get() = release?.tag
    private var readyApk: File? = null
    private var mirror: CoreMirror? = null
    private var nextCheck = 0L
    private var nextMirrorCheck = 0L
    override val busy get() = phase == UpdatePhase.CHECKING || phase == UpdatePhase.DOWNLOADING
    /** The player is in the middle of installing an APK, possibly in the system's settings or installer. */
    val installing get() = phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.READY

    override fun setServer(address: String): Boolean {
        val next = if (address.isBlank()) null else CoreMirror.parse(address) ?: return false
        if (next != server) {
            server = next
            foundServer = null
            nextMirrorCheck = 0
            prefs.edit().putString(SERVER, next).apply()
        }
        return true
    }

    override fun restart() {
        // The process is about to be killed on screen, which must not count against its core.
        coreHost.hidden()
        RestartActivity.launch(app)
    }

    override fun check(manual: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val online = manual || now >= nextCheck
        val nearby = online || now >= nextMirrorCheck
        if (busy || !nearby) return
        val before = phase
        phase = UpdatePhase.CHECKING
        nextMirrorCheck = now + 5 * 60 * 1000
        viewModelScope.launch {
            val chosen = server
            mirror = if (chosen != null) CoreMirror(chosen) else {
                attempt { MirrorFinder.find(app) { ensureActive() } }.getOrNull().also { if (server == null) foundServer = it?.address }
            }
            // Each source only adds something newer than the one before it, so a mirror that lags behind does no harm.
            val sources = listOfNotNull(mirror, GitHubReleases.takeIf { online })
            val content = sources.map { source ->
                attempt { coreHost.fetch(source) { ensureActive() } }.onSuccess { it?.let(coreHost::announce) }
            }
            val apks = sources.map { source -> attempt { source.release() }.getOrNull() }
            val github = if (online) apks.last() else null
            val latest = newestApk(github, apks + release, BuildConfig.VERSION_CODE)
            if (latest != release) readyApk = null
            release = latest
            if (online) {
                val complete = github != null && content.last().isSuccess
                nextCheck = SystemClock.elapsedRealtime() + if (complete) 6 * 60 * 60 * 1000 else 60_000
            }
            phase = when {
                readyApk?.isFile == true -> UpdatePhase.READY
                release != null -> UpdatePhase.AVAILABLE
                else -> verdict(before, online, readyContent != null, content, apks.any { it != null })
            }
            // The address changed in the meantime, so the answer above is not about the one on screen.
            if (nextMirrorCheck == 0L) check()
        }
    }

    private suspend fun <T> attempt(work: CoroutineScope.() -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(work())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("QijianUpdate", "Update source failed: $failure")
            Result.failure(failure)
        }
    }

    override fun download() {
        val latest = release ?: return
        if (busy) return
        phase = UpdatePhase.DOWNLOADING
        viewModelScope.launch {
            try {
                // The copy nearby is quicker to get. GitHub steps in if it is missing, damaged or out of reach.
                readyApk = mirror?.let { nearby -> attempt { fetch(latest, nearby) { ensureActive() } }.getOrNull() }
                    ?: withContext(Dispatchers.IO) { fetch(latest, GitHubReleases) { ensureActive() } }
                phase = UpdatePhase.READY
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                phase = UpdatePhase.ERROR
            }
        }
    }

    private fun fetch(latest: GitHubRelease, source: UpdateSource, checkCancelled: () -> Unit): File {
        val dir = File(app.cacheDir, "updates")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val apk = File.createTempFile("qijian-", ".apk", dir)
        try {
            source.apk(latest) { input ->
                apk.outputStream().buffered().use { GitHubReleases.verifyDownload(latest, input, it, checkCancelled) }
            } ?: throw IOException("Missing APK ${latest.tag}")
            verifyPackage(apk, latest)
            return apk
        } catch (failure: Exception) {
            apk.delete()
            throw failure
        }
    }

    override fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || app.packageManager.canRequestPackageInstalls()

    override fun permissionIntent() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))

    override fun installIntent(): Intent? {
        val apk = readyApk?.takeIf { it.isFile } ?: run {
            phase = UpdatePhase.ERROR
            return null
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    // Android rechecks APK signatures at install time. Reject mismatched packages before opening the installer, too.
    @Suppress("DEPRECATION")
    private fun verifyPackage(apk: File, release: GitHubRelease) {
        val pm = app.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val candidate = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: throw IOException("Unreadable APK")
        val installed = pm.getPackageInfo(app.packageName, flags)
        fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
        fun PackageInfo.signers(): Set<Signature> = if (Build.VERSION.SDK_INT >= 28) {
            signingInfo?.apkContentsSigners.orEmpty().toSet()
        } else signatures.orEmpty().toSet()
        val trusted = installed.signers()
        if (candidate.packageName != app.packageName || candidate.code() != release.versionCode ||
            candidate.code() <= installed.code() || candidate.versionName != release.tag.removePrefix("v") ||
            trusted.isEmpty() || candidate.signers() != trusted) {
            throw IOException("Update package does not match installed app")
        }
    }

    private companion object { const val SERVER = "server" }
}
