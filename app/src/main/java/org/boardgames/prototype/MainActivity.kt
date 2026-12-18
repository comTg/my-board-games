package org.boardgames.prototype

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val model: LobbyModel by viewModels()
    private val updater: ReleaseUpdater by viewModels()
    private val player get() = (application as QijianApplication).player
    private var diagnostics by mutableStateOf(false)
    private var started by mutableStateOf(false)
    private var startGeneration by mutableStateOf(0)
    private var resumed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        diagnostics = savedInstanceState?.getBoolean("diagnostics") == true
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(clear),
            navigationBarStyle = SystemBarStyle.dark(clear),
        )
        setContent {
            val state by player.state.collectAsState()
            // Both modes share the same device identity. Stop one endpoint before opening the other.
            LaunchedEffect(started, startGeneration, diagnostics) {
                if (started && diagnostics) {
                    player.setForeground(false)
                    player.awaitStopped()
                    delay(350)
                    model.setForeground(true, state.relayAddress)
                } else if (started) {
                    model.setForeground(false)
                    model.stop()
                    model.state.first { !it.busy }
                    player.setForeground(true)
                }
            }
            if (diagnostics) {
                BackHandler { diagnostics = false }
                QijianTheme {
                    val panel by model.friends.collectAsState()
                    val hasFriend = state.relayAddress != null && panel.friend?.relay?.let(::parseRelayAddress) == state.relayAddress
                    if (panel.visible && hasFriend) Friends(model, panel) else Lobby(model, hasFriend, state.relayAddress)
                }
            } else {
                if (BuildConfig.DEBUG) {
                    QijianApp(state, player::dispatch, openDiagnostics = { diagnostics = true })
                } else {
                    var showUpdates by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(resumed) { if (resumed) updater.check() }
                    QijianApp(state, player::dispatch, openDiagnostics = { diagnostics = true },
                        openUpdates = { showUpdates = true; updater.check() }, hasUpdate = updater.release != null)
                    if (showUpdates) QijianTheme {
                        ReleaseUpdateDialog(updater, resumed, state.match?.let { it.result == null } == true) { showUpdates = false }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("diagnostics", diagnostics)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        started = true
        startGeneration++
    }

    override fun onResume() {
        super.onResume()
        resumed = true
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onStop() {
        started = false
        if (!isChangingConfigurations) {
            player.setForeground(false, keepMatchTransport = !diagnostics)
            model.setForeground(false)
            model.stop()
        }
        super.onStop()
    }
}

@Composable
private fun Friends(model: LobbyModel, panel: FriendPanel) {
    val state by model.state.collectAsState()
    Scaffold { inset ->
        Column(
            Modifier.fillMaxSize().padding(inset).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("已配对设备", style = MaterialTheme.typography.headlineMedium)
            panel.friend?.let { friend ->
                Text("设备 · ${friend.id.takeLast(8)}")
                Text("使用本机配置的中继")
            }
            Text("双方都需要配对，并打开此页面。切到后台后会停止监听。")
            Text(panel.status, style = MaterialTheme.typography.titleLarge)
            Button(model::inviteFriend, enabled = panel.online && !panel.sending) { Text("邀请玩五子棋") }
            panel.delivery?.let { Text(it) }
            if (panel.incoming) {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("收到五子棋邀请", style = MaterialTheme.typography.titleLarge)
                        Text("好友邀请你玩五子棋。这是测试邀请，暂不会开始对局。")
                        OutlinedButton(model::dismissInvite) { Text("知道了") }
                    }
                }
            }
            if (!state.busy) OutlinedButton(model::startFriends) { Text("重新连接") }
            OutlinedButton(model::closeFriends) { Text("返回通信测试") }
            OutlinedButton(model::unpair) { Text("解除配对") }
        }
    }
}

@Composable
private fun Lobby(model: LobbyModel, hasFriend: Boolean, relay: String?) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    var hosting by remember { mutableStateOf(true) }
    var relayOnly by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("你好，联机成功！") }

    Scaffold { inset ->
        Column(
            Modifier.fillMaxSize().padding(inset).imePadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("好友联机测试", style = MaterialTheme.typography.headlineMedium)
            Text("两台设备交换一次消息。此版本还没有棋盘。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(hosting, { hosting = true }, { Text("创建房间") }, enabled = !state.busy)
                FilterChip(!hosting, { hosting = false }, { Text("加入房间") }, enabled = !state.busy)
            }
            Text(if (relay == null) "请返回游戏页，在「中继设置」中配置地址。" else "双方须使用相同的中继地址。")
            if (!hosting) {
                OutlinedTextField(
                    code, { if (it.length <= 2048) code = it },
                    label = { Text("邀请码") }, modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy, maxLines = 4,
                )
                Text("诊断邀请码不包含中继地址，旧版诊断邀请码需要重新生成。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    message, { if (it.length <= 1024) message = it },
                    label = { Text("回显消息") }, modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy, maxLines = 3,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Switch(relayOnly, { relayOnly = it }, enabled = !state.busy)
                Text("仅经中继（关闭本机 UDP 直连）")
            }
            if (state.busy) {
                OutlinedButton(model::stop) { Text("取消") }
            } else if (hosting) {
                Button({ relay?.let { model.host(it, relayOnly) } }, enabled = relay != null) { Text("建房并生成邀请") }
            } else {
                Button({ relay?.let { model.join(it, code, relayOnly, message) } }, enabled = relay != null && code.isNotBlank() && message.isNotBlank()) {
                    Text("加入并发送回显")
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.status, color = if (state.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!state.busy && state.peer != null) {
                        OutlinedButton(model::pair) { Text(if (hasFriend) "用这台设备重新配对" else "配对这台设备") }
                    }
                    state.echo?.let { echo -> Card { Text("消息：$echo", Modifier.padding(12.dp)) } }
                    state.route?.let { Text("路径采样：$it") }
                    state.invitation?.let { invitation ->
                        Text("把一次性邀请码发给好友。首次有效加入后即失效。")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({
                                val payload = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, invitation)
                                context.startActivity(Intent.createChooser(payload, "分享好友邀请"))
                            }) { Text("分享邀请") }
                            OutlinedButton({
                                val clip = ClipData.newPlainText("好友邀请码", invitation)
                                clip.description.extras = PersistableBundle().apply {
                                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                                }
                                clipboard.setPrimaryClip(clip)
                            }) { Text("复制邀请码") }
                        }
                    }
                }
            }
            if (hasFriend) {
                OutlinedButton(model::openFriends, enabled = !state.busy) { Text("已配对设备") }
            }
        }
    }
}
