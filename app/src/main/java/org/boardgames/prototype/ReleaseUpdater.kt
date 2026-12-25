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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.boardgames.prototype.host.AppUpdates
import org.boardgames.prototype.host.UpdatePhase

class UpdateFileProvider : FileProvider()

internal class ReleaseUpdater(private val app: Application) : AndroidViewModel(app), AppUpdates {
    override val installedVersion get() = BuildConfig.VERSION_NAME
    override var phase by mutableStateOf(UpdatePhase.IDLE)
        private set
    private var release by mutableStateOf<GitHubRelease?>(null)
    override val newVersion get() = release?.tag
    private var readyApk: File? = null
    private var nextCheck = 0L
    override val busy get() = phase == UpdatePhase.CHECKING || phase == UpdatePhase.DOWNLOADING

    override fun check(manual: Boolean) {
        if (busy || (!manual && SystemClock.elapsedRealtime() < nextCheck)) return
        phase = UpdatePhase.CHECKING
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { GitHubReleases.latest(BuildConfig.VERSION_CODE.toLong()) }
                if (latest != release) readyApk = null
                release = latest
                nextCheck = SystemClock.elapsedRealtime() + 6 * 60 * 60 * 1000
                phase = when {
                    readyApk?.isFile == true -> UpdatePhase.READY
                    latest != null -> UpdatePhase.AVAILABLE
                    else -> UpdatePhase.CURRENT
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                nextCheck = SystemClock.elapsedRealtime() + 60_000
                phase = UpdatePhase.ERROR
            }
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
}
