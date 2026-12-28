package org.boardgames.prototype

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.boardgames.prototype.host.AppUpdates
import org.boardgames.prototype.host.UpdatePhase

/** Game content updates by itself, so it is often newer than the APK. An offer of a new APK only makes sense next to both. */
internal fun versionLine(content: String, apk: String) =
    if (content == apk) "当前版本 $apk" else "当前版本 $content，安装包 $apk"

@Composable
internal fun ReleaseUpdateDialog(updater: AppUpdates, foreground: Boolean, activeMatch: Boolean, dismiss: () -> Unit) {
    var installWhenReady by rememberSaveable { mutableStateOf(false) }
    var installMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val phase = updater.phase
    val latest = updater.newVersion
    // A new APK brings its own game content, so it goes first.
    val content = updater.readyContent.takeIf { latest == null }
    var server by rememberSaveable { mutableStateOf(updater.server.orEmpty()) }
    val context = LocalContext.current
    val apk = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    var badServer by remember { mutableStateOf(false) }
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
                QMeta(versionLine(updater.installedVersion, apk))
                Text(if (content != null) "新内容 $content 已就绪，重新打开后生效。" else when (phase) {
                    UpdatePhase.IDLE -> "可以检查是否有新版本。"
                    UpdatePhase.CHECKING -> "正在检查更新…"
                    UpdatePhase.CURRENT -> "已经是最新版本。"
                    UpdatePhase.AVAILABLE -> "有新安装包 $latest。下载后由 Android 确认安装。"
                    UpdatePhase.DOWNLOADING -> "正在下载并验证新版本…"
                    UpdatePhase.READY -> "$latest 已通过验证，可以安装。"
                    UpdatePhase.ERROR -> "未能获取或验证更新。请检查网络后重试。"
                })
                if (activeMatch && (latest != null || content != null)) QMeta("更新会结束当前对局，建议下完再更新。")
                installMessage?.let { QMeta(it) }
                OutlinedTextField(server, { if (it.length <= 256) { server = it; badServer = !updater.setServer(it) } },
                    Modifier.fillMaxWidth(), label = { Text("局域网更新服务") }, placeholder = { Text("192.168.1.10:8840") },
                    supportingText = { Text(when {
                        badServer -> "填内网 IP，或 https 地址"
                        server.isNotBlank() -> ""
                        else -> updater.foundServer?.let { "已自动连接 ${it.substringAfter("://")}" } ?: "留空会自动查找"
                    }) }, isError = badServer,
                    singleLine = true, shape = QStepShape, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            }
        },
        confirmButton = {
            val label = when {
                content != null -> "立即重启"
                phase == UpdatePhase.READY -> "安装更新"
                latest != null -> "下载并安装"
                else -> "检查更新"
            }
            QButton(label, enabled = content != null || !updater.busy) {
                installMessage = null
                when {
                    content != null -> updater.restart()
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
