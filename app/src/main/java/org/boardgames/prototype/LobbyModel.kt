package org.boardgames.prototype

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class LobbyState(
    val status: String = "选择建房或加入",
    val busy: Boolean = false,
    val invitation: String? = null,
    val relay: String? = null,
    val echo: String? = null,
    val route: String? = null,
    val peer: String? = null,
    val relayOnly: Boolean = false,
    val error: Boolean = false,
)

internal data class FriendProfile(val id: String, val relay: String, val relayOnly: Boolean)

internal data class FriendPanel(
    val friend: FriendProfile? = null,
    val visible: Boolean = friend != null,
    val status: String = "正在检查好友是否在线…",
    val online: Boolean = false,
    val sending: Boolean = false,
    val incoming: Boolean = false,
    val delivery: String? = null,
)

internal class LobbyModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("paired-device-v1", 0)
    private val mutableState = MutableStateFlow(LobbyState())
    private val mutableFriends = MutableStateFlow(FriendPanel(readFriend()))
    val state = mutableState.asStateFlow()
    val friends = mutableFriends.asStateFlow()
    private var job: Job? = null
    private var foreground = false
    private var configuredRelay: String? = null
    private var friendHandle = 0L

    fun host(relay: String, relayOnly: Boolean) = start("正在启动房间…", relayOnly) { key ->
        NativeTransport.startHost(key, relay, relayOnly)
    }

    fun join(relay: String, invitation: String, relayOnly: Boolean, message: String) = start("正在读取邀请…", relayOnly) { key ->
        NativeTransport.startJoin(key, relay, invitation, relayOnly, message)
    }

    fun stop() { job?.cancel() }

    fun setForeground(active: Boolean, relay: String? = null) {
        foreground = active
        configuredRelay = relay
        if (active) startFriends() else if (mutableFriends.value.visible) stop()
    }

    fun pair() {
        val current = mutableState.value
        if (current.busy) return
        val profile = FriendProfile(current.peer ?: return, current.relay ?: return, current.relayOnly)
        prefs.edit().putString("id", profile.id).putString("relay", profile.relay)
            .putBoolean("relayOnly", profile.relayOnly).apply()
        mutableFriends.value = FriendPanel(profile)
        startFriends()
    }

    fun openFriends() {
        if (mutableState.value.busy || mutableFriends.value.friend == null) return
        mutableFriends.value = FriendPanel(mutableFriends.value.friend)
        startFriends()
    }

    fun closeFriends() {
        mutableFriends.value = FriendPanel(mutableFriends.value.friend, visible = false)
        stop()
    }

    fun unpair() {
        prefs.edit().clear().apply()
        mutableFriends.value = FriendPanel()
        mutableState.value = mutableState.value.copy(peer = null)
        stop()
    }

    fun inviteFriend() {
        val current = mutableFriends.value
        if (!current.online || current.sending || friendHandle == 0L) return
        val queued = NativeTransport.inviteFriend(friendHandle)
        mutableFriends.value = current.copy(sending = queued, delivery = if (queued) "正在发送邀请…" else "邀请未发送，请重试。")
    }

    fun dismissInvite() { mutableFriends.value = mutableFriends.value.copy(incoming = false) }

    fun startFriends() {
        val panel = mutableFriends.value
        val friend = panel.friend ?: return
        if (!foreground || !panel.visible || mutableState.value.busy || configuredRelay == null ||
            parseRelayAddress(friend.relay) != configuredRelay) return
        mutableFriends.value = FriendPanel(friend, status = "正在连接中继…")
        start("", friend.relayOnly, friendMode = true) { key ->
            NativeTransport.startFriends(key, friend.relay, friend.id, friend.relayOnly)
        }
    }

    private fun readFriend(): FriendProfile? {
        val id = prefs.getString("id", null) ?: return null
        val relay = prefs.getString("relay", null) ?: return null
        return FriendProfile(id, relay, prefs.getBoolean("relayOnly", false))
    }

    private fun start(status: String, relayOnly: Boolean, friendMode: Boolean = false, open: (ByteArray) -> Long) {
        if (mutableState.value.busy) return
        mutableState.value = if (friendMode) mutableState.value.copy(busy = true)
            else LobbyState(status = status, busy = true, relayOnly = relayOnly)
        job = viewModelScope.launch {
            var handle = 0L
            var cancelled = false
            try {
                withContext(Dispatchers.IO) {
                    val key = DeviceIdentity.load(app)
                    try {
                        handle = open(key)
                    } finally {
                        key.fill(0)
                    }
                }
                check(handle != 0L)
                if (friendMode) friendHandle = handle
                var terminal = false
                while (!terminal) {
                    val text = withContext(Dispatchers.IO) { NativeTransport.nextEvent(handle) }
                        ?: error("原生网络任务未返回结果")
                    if (text.isEmpty()) continue
                    terminal = if (friendMode) receiveFriend(JSONObject(text)) else receive(JSONObject(text))
                }
            } catch (reason: CancellationException) {
                cancelled = true
                if (!friendMode) mutableState.value = LobbyState(status = "已取消", busy = true)
                throw reason
            } catch (_: LinkageError) {
                fail("无法加载原生网络库，请确认 APK 支持本机架构。", friendMode)
            } catch (_: Exception) {
                fail("无法读取设备身份或启动网络会话。", friendMode)
            } finally {
                friendHandle = 0L
                if (handle != 0L) {
                    withContext(NonCancellable) {
                        if (cancelled) awaitNativeStop(handle)
                        NativeTransport.closeSession(handle)
                    }
                }
                mutableState.value = mutableState.value.copy(busy = false, invitation = null)
                if (friendMode && cancelled && mutableFriends.value.visible) {
                    mutableFriends.value = FriendPanel(mutableFriends.value.friend)
                    startFriends() // Restarts only if the Activity returned before cancellation finished.
                }
            }
        }
    }

    private suspend fun awaitNativeStop(handle: Long) = withContext(Dispatchers.IO) {
        // Give the old endpoint time to release its relay registration before rebinding it.
        NativeTransport.cancelSession(handle)
        repeat(8) { if (NativeTransport.nextEvent(handle) == null) return@withContext }
    }

    private fun receive(event: JSONObject): Boolean {
        val current = mutableState.value
        when (event.getString("type")) {
            "ready" -> mutableState.value = current.copy(
                status = "等待好友加入",
                invitation = event.getString("invitation"),
                relay = event.getString("relay"),
            )
            "joining" -> mutableState.value = current.copy(
                status = "正在连接房主并发送消息…",
                relay = event.getString("relay"),
            )
            "echo" -> {
                val start = pathName(event.getString("start_path"))
                val end = pathName(event.getString("end_path"))
                mutableState.value = current.copy(
                    status = "回显成功",
                    echo = event.getString("message"),
                    route = "开始：$start · 完成：$end",
                    peer = event.getString("peer"),
                )
                return true
            }
            "error" -> {
                fail(event.getString("message"), false)
                return true
            }
            else -> error("无法识别的原生事件")
        }
        return false
    }

    private fun receiveFriend(event: JSONObject): Boolean {
        val current = mutableFriends.value
        when (event.getString("type")) {
            "friend_ready" -> mutableFriends.value = current.copy(status = "正在检查好友是否在线…")
            "friend_presence" -> {
                val online = event.getBoolean("online")
                mutableFriends.value = current.copy(online = online, status = if (online) "好友在线" else "未检测到好友在线")
            }
            "friend_invite_received" -> mutableFriends.value = current.copy(incoming = true)
            "friend_invite_result" -> mutableFriends.value = current.copy(
                sending = false,
                delivery = if (event.getBoolean("delivered")) "邀请已送达" else "邀请未送达，好友可能已离线。",
            )
            "error" -> {
                fail(event.getString("message"), true)
                return true
            }
            else -> error("无法识别的好友事件")
        }
        return false
    }

    private fun fail(message: String, friendMode: Boolean) {
        if (friendMode) mutableFriends.value = mutableFriends.value.copy(status = message, online = false, sending = false)
        else mutableState.value = mutableState.value.copy(status = message, error = true)
    }

    private fun pathName(value: String): String = when (value) {
        "direct" -> "直连"
        "relay" -> "中继"
        else -> "未检测到"
    }
}
