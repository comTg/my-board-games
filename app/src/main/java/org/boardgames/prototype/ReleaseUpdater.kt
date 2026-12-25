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

    override fun restart() = RestartActivity.launch(app)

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
            val mirror = if (chosen != null) CoreMirror(chosen) else {
                attempt { MirrorFinder.find(app) { ensureActive() } }.getOrNull().also { if (server == null) foundServer = it?.address }
            }
            // Each source only adds something newer than the one before it, so a mirror that lags behind does no harm.
            val content = listOfNotNull(mirror, GitHubCores.takeIf { online }).map { source ->
                attempt { coreHost.fetch(source) { ensureActive() } }.onSuccess { it?.let(coreHost::announce) }
            }
            val apk = if (online) attempt { GitHubReleases.latest(BuildConfig.VERSION_CODE.toLong()) } else null
            apk?.onSuccess { latest ->
                if (latest != release) readyApk = null
                release = latest
            }
            if (online) nextCheck = SystemClock.elapsedRealtime() + if (apk?.isSuccess == true) 6 * 60 * 60 * 1000 else 60_000
            phase = when {
                readyApk?.isFile == true -> UpdatePhase.READY
                release != null -> UpdatePhase.AVAILABLE
                // Away from home the mirror is simply out of reach, but one that answers has to deliver.
                readyContent == null && content.any { it.exceptionOrNull() is UnusableCore } -> UpdatePhase.ERROR
                (content + apk).any { it?.isSuccess == true } -> UpdatePhase.CURRENT
                online -> UpdatePhase.ERROR
                else -> before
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
                readyApk = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "updates")
                    dir.mkdirs()
                    dir.listFiles()?.forEach { it.delete() }
                    val apk = File.createTempFile("qijian-", ".apk", dir)
                    try {
                        apk.outputStream().buffered().use { GitHubReleases.download(latest, it) { ensureActive() } }
                        verifyPackage(apk, latest)
                        apk
                    } catch (failure: Exception) {
                        apk.delete()
                        throw failure
                    }
                }
                phase = UpdatePhase.READY
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                phase = UpdatePhase.ERROR
            }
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
