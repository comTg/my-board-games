package org.boardgames.prototype

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import org.boardgames.prototype.host.AppUpdates
import org.boardgames.prototype.host.UpdatePhase

@Composable
internal fun ReleaseUpdateDialog(updater: AppUpdates, foreground: Boolean, activeMatch: Boolean, dismiss: () -> Unit) {
    var installWhenReady by rememberSaveable { mutableStateOf(false) }
    var installMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val phase = updater.phase
    val latest = updater.newVersion
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (updater.canInstall()) installWhenReady = true
        else installMessage = "需要在系统设置中允许棋间安装应用，之后可以再试。"
    }

    LaunchedEffect(phase, foreground, installWhenReady) {
        if (phase == UpdatePhase.ERROR) installWhenReady = false
        if (phase != UpdatePhase.READY || !foreground || !installWhenReady) return@LaunchedEffect
        installWhenReady = false
        try {
            if (updater.canInstall()) {
                updater.installIntent()?.let(installer::launch)
            } else {
                permission.launch(updater.permissionIntent())
            }
        } catch (_: ActivityNotFoundException) {
            installMessage = "无法打开系统安装器或设置。请从 GitHub Releases 手动下载安装。"
        } catch (_: SecurityException) {
            installMessage = "系统不允许棋间安装应用。请从 GitHub Releases 手动下载安装。"
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        shape = QStepShape,
        containerColor = Q.surface,
        title = { Text("棋间更新", color = Q.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QMeta("当前版本 ${updater.installedVersion} · GitHub Releases")
                Text(when (phase) {
                    UpdatePhase.IDLE -> "可以检查是否有新版本。"
                    UpdatePhase.CHECKING -> "正在检查更新…"
                    UpdatePhase.CURRENT -> "已经是最新版本。"
                    UpdatePhase.AVAILABLE -> "发现新版本 $latest。下载后由 Android 确认安装。"
                    UpdatePhase.DOWNLOADING -> "正在下载并验证新版本…"
                    UpdatePhase.READY -> "$latest 已通过验证，可以安装。"
                    UpdatePhase.ERROR -> "未能获取或验证更新。请检查网络后重试。"
                })
                if (activeMatch && latest != null) QMeta("安装更新会结束当前对局，建议下完再更新。")
                installMessage?.let { QMeta(it) }
            }
        },
        confirmButton = {
            val label = when {
                phase == UpdatePhase.READY -> "安装更新"
                latest != null -> "下载并安装"
                else -> "检查更新"
            }
            QButton(label, enabled = !updater.busy) {
                installMessage = null
                when {
                    phase == UpdatePhase.READY -> installWhenReady = true
                    latest != null -> {
                        installWhenReady = true
                        updater.download()
                    }
                    else -> updater.check(manual = true)
                }
            }
        },
        dismissButton = { QButton("关闭", tone = QTone.GHOST, onClick = dismiss) },
    )
}
