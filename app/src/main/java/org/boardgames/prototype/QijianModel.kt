package org.boardgames.prototype

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class QijianModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("qijian-player-v1", 0)
    private val mutableState = MutableStateFlow(QijianState())
    val state = mutableState.asStateFlow()
    private var page = QijianPage.GAMES
    private var message: String? = null
    private var self: String? = null
    private var friend = loadFriend()
    private var online = false
    private var ready = false
    private var foreground = false
    private var worker: Job? = null
    private var handle = 0L
    private var lastProbe = 0L
    private var probing = false
    private var retryTransportAt = 0L
    private val calls = mutableMapOf<String, (JSONObject?) -> Unit>()

    private data class Code(val prefix: String, val peer: String, val token: String) {
        override fun toString() = "$prefix.$peer.$token"
    }
    private data class Pairing(
        val code: Code, val peer: String, val host: Boolean, val until: Long,
        var confirmed: Boolean = false, var remote: Boolean = false,
    )
    private var pairCode: Code? = null
    private var pairCodeUntil = 0L
    private var pairing: Pairing? = null
    private var pairReceipt: Pairing? = null
    private var pairCalling = false
    private var lastPairPoll = 0L

    private data class Offer(
        val id: String, val type: QijianInviteType, val outbound: Boolean, val until: Long,
        var status: QijianInviteStatus, var peer: String? = null,
    )
    private var offer: Offer? = null
    private var opening = false
    private var lastOpening = 0L
    private var openUntil = 0L

    private data class Game(
        val id: String, val peer: String, val host: Boolean, val type: QijianInviteType,
        var position: GomokuPosition = GomokuPosition.initial,
        var candidate: Int? = null,
        var pending: Boolean = false,
        var lastSeen: Long = now(),
        var connected: Boolean = true,
        var lastCheck: Long = 0,
        var checking: Boolean = false,
    ) {
        val myStone get() = if (host) 1 else 2
    }
    private var game: Game? = null
    // Keep one final snapshot available if a rematch starts before the guest syncs.
    private var previousFinish: Game? = null

    private fun replaceGame(next: Game) {
        previousFinish = game?.takeIf { it.host && it.position.winner != null }
        game = next
    }

    init {
        publish()
        viewModelScope.launch {
            while (isActive) {
                if (foreground) tick()
                delay(500)
            }
        }
    }

    fun setForeground(active: Boolean, keepMatchTransport: Boolean = false) {
        foreground = active
        if (active) {
            retryTransportAt = 0
            game?.lastCheck = 0
            connect()
        } else if (keepMatchTransport && game?.let { it.position.winner == null } == true) {
            // Keep the same iroh endpoint while an in-memory game is suspended. It can
            // follow network changes; rebinding on every brief background hop breaks that continuity.
            online = false
            probing = false
            pairCalling = false
            calls.clear()
            pauseGame()
        } else {
            worker?.cancel()
            transportDown()
        }
        publish()
    }

    suspend fun awaitStopped() { worker?.join() }

    fun dispatch(action: QijianAction) {
        if (action != QijianAction.ClearMessage) message = null
        when (action) {
            is QijianAction.Navigate -> page = action.page
            is QijianAction.EnterPair -> enterPair(action.code)
            is QijianAction.JoinRoom -> joinRoom(action.code)
            is QijianAction.Select -> game?.takeIf {
                it.connected && !it.pending && it.position.winner == null && it.position.turn == it.myStone &&
                    action.index in it.position.board.indices && it.position.board[action.index] == 0
            }?.candidate = action.index
            QijianAction.GeneratePairCode -> generatePair()
            QijianAction.ConfirmPair -> confirmPair()
            QijianAction.CancelPair -> cancelPair()
            QijianAction.Unpair -> unpair()
            QijianAction.Invite -> inviteFriend()
            QijianAction.CreateRoom -> createRoom()
            QijianAction.Accept -> acceptOffer()
            QijianAction.Decline -> declineOffer()
            QijianAction.CancelInvite -> cancelOffer()
            QijianAction.Play -> submitMove(false)
            QijianAction.Resign -> submitMove(true)
            QijianAction.Retry -> {
                game?.let { it.lastSeen = now(); it.lastCheck = 0; pollGame(it) }
                retryTransportAt = 0
                connect()
            }
            QijianAction.Rematch -> {
                if (friend != null && game?.peer == friend && online) inviteFriend() else createRoom()
            }
            QijianAction.ClearMessage -> message = null
        }
        publish()
    }

    private fun loadFriend(): String? {
        if (prefs.contains("friend")) return prefs.getString("friend", null)?.takeIf(PEER::matches)
        // Migrate an authenticated diagnostic pairing on the same configured relay only.
        val legacy = app.getSharedPreferences("paired-device-v1", 0)
        if (legacy.getString("relay", null)?.trimEnd('/') != DEFAULT_RELAY) return null
        return legacy.getString("id", null)?.takeIf(PEER::matches)
    }

    private fun connect() {
        if (!foreground || worker != null || now() < retryTransportAt) return
        worker = viewModelScope.launch {
            var current = 0L
            try {
                withContext(Dispatchers.IO) {
                    val key = DeviceIdentity.load(app)
                    try { current = NativeTransport.startPlay(key, DEFAULT_RELAY, false) }
                    finally { key.fill(0) }
                }
                check(current != 0L)
                handle = current
                while (isActive) {
                    val text = withContext(Dispatchers.IO) { NativeTransport.nextPlayEvent(current) } ?: break
                    if (text.isEmpty()) delay(65) else receive(JSONObject(text))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: LinkageError) {
                message = "无法加载联机库，请检查 APK 架构。"
            } catch (_: Exception) {
                message = "无法连接棋室，稍后会自动重试。"
            } finally {
                if (current != 0L) withContext(NonCancellable + Dispatchers.IO) { NativeTransport.closePlay(current) }
                worker = null
                transportDown()
                retryTransportAt = now() + 3_000
                publish()
            }
        }
    }

    private fun transportDown() {
        handle = 0
        ready = false
        online = false
        probing = false
        calls.clear()
        pairCalling = false
        opening = false
        offer?.takeIf { it.status == QijianInviteStatus.SENDING }?.status = QijianInviteStatus.FAILED
        pauseGame()
    }

    private fun pauseGame() {
        game?.let { it.checking = false; it.pending = false; it.candidate = null; it.connected = false }
    }

    private fun receive(event: JSONObject) {
        if (handle == 0L) return
        if (!foreground) {
            when (event.optString("type")) {
                "incoming" -> NativeTransport.playReply(handle, event.getLong("inbound"), answer("offline").toString())
                "reply", "unreachable" -> calls.remove(event.optString("id"))
                "ready" -> { self = event.getString("peer"); ready = true }
            }
            return
        }
        when (event.optString("type")) {
            "ready" -> {
                self = event.getString("peer")
                ready = true
                lastProbe = 0
                lastPairPoll = 0
                lastOpening = 0
                game?.lastCheck = 0
            }
            "reply", "unreachable" -> {
                val reply = event.optString("body").takeIf(String::isNotEmpty)?.let(::parse)
                calls.remove(event.optString("id"))?.invoke(reply)
            }
            "incoming" -> {
                val body = parse(event.optString("body"))
                val result = if (body == null) answer("invalid") else incoming(event.getString("peer"), body)
                NativeTransport.playReply(handle, event.getLong("inbound"), result.toString())
            }
            "error" -> message = "中继暂不可达，正在重试。"
        }
        publish()
    }

    private fun request(peer: String, body: JSONObject, done: (JSONObject?) -> Unit = {}) {
        val id = token()
        if (!ready || calls.size >= 24 || !NativeTransport.playRequest(handle, peer, id, body.toString())) {
            done(null)
            return
        }
        calls[id] = done
    }

    private fun tick() {
        val time = now()
        connect()
        if (pairCode != null && time >= pairCodeUntil) pairCode = null
        pairing?.takeIf { time >= it.until }?.let { pairing = null; message = "配对请求已过期。" }
        pairReceipt?.takeIf { time >= it.until }?.let { pairReceipt = null }
        offer?.let {
            if (it.status in PENDING && time >= if (it.status == QijianInviteStatus.OPENING) openUntil else it.until) {
                it.status = QijianInviteStatus.EXPIRED
            }
        }
        if (ready) {
            val pairedId = friend
            if (pairedId != null && !probing && time - lastProbe >= 4_000) {
                lastProbe = time; probing = true
                request(pairedId, packet("presence")) { online = friend == pairedId && it?.optString("status") == "ok"; probing = false }
            }
            val pair = pairing
            if (pair != null && !pair.host && pair.confirmed && !pairCalling && time - lastPairPoll >= 2_000) pollPair(pair)
            val activeOffer = offer
            if (activeOffer != null && activeOffer.status == QijianInviteStatus.OPENING && !opening && time - lastOpening >= 2_000) open(activeOffer)
            val active = game
            if (active != null && active.position.winner == null && !active.checking && time - active.lastCheck >= 3_000) pollGame(active)
        }
        publish()
    }

    private fun requireReady(): Boolean {
        if (ready) return true
        message = "棋室正在连接中继，请稍后再试。"
        return false
    }

    private fun generatePair() {
        if (!requireReady()) return
        if (friend != null) { message = "已保存一位好友，请先解除原配对。"; return }
        if (pairing != null || pairCalling) { page = QijianPage.PAIR_CONFIRM; return }
        pairCode = Code(PAIR, self ?: return, token())
        pairCodeUntil = now() + CODE_TTL
        page = QijianPage.PAIR
    }

    private fun enterPair(raw: String) {
        val code = decode(raw, PAIR) ?: run { message = codeError(raw, PAIR); return }
        if (!requireReady()) return
        if (code.peer == self) { message = "请输入好友的配对码，不能与本机配对。"; return }
        if (friend != null && friend != code.peer) { message = "首版仅保存一位好友，请先解除原配对。"; return }
        if (pairing != null || pairCalling) { message = "已有配对请求正在处理。"; return }
        pairCalling = true
        request(code.peer, packet("pair_join", code.token)) { reply ->
            pairCalling = false
            if (reply?.optString("status") == "ok") {
                pairing = Pairing(code, code.peer, false, now() + CODE_TTL)
                page = QijianPage.PAIR_CONFIRM
            } else message = if (reply == null) "无法连接好友设备。" else "配对码已失效，或好友正在忙。"
        }
    }

    private fun confirmPair() {
        val current = pairing ?: return
        current.confirmed = true
        if (current.host) finishPairIfApproved(current) else if (ready && !pairCalling) pollPair(current)
    }

    private fun pollPair(pair: Pairing) {
        pairCalling = true
        lastPairPoll = now()
        request(pair.peer, packet("pair_vote", pair.code.token)) { reply ->
            pairCalling = false
            if (pairing !== pair) return@request
            when (reply?.optString("status")) {
                "ok" -> { pair.remote = true; finishPairIfApproved(pair) }
                "invalid" -> { pairing = null; page = QijianPage.PAIR; message = "好友已取消配对，或配对码已过期。" }
            }
        }
    }

    private fun finishPairIfApproved(pair: Pairing) {
        if (!pair.confirmed || !pair.remote) return
        friend = pair.peer
        prefs.edit().putString("friend", pair.peer).apply()
        pairing = null
        pairCode = null
        if (pair.host) pairReceipt = pair
        lastProbe = 0
        page = QijianPage.FRIENDS
        message = "配对成功。"
    }

    private fun cancelPair() {
        val current = pairing
        if (current != null) request(current.peer, packet("pair_cancel", current.code.token))
        pairing = null
        pairCode = null
        page = QijianPage.FRIENDS
    }

    private fun unpair() {
        if (offer?.type == QijianInviteType.DIRECT && offer?.status in PENDING) cancelOffer()
        friend = null
        pairReceipt = null
        online = false
        prefs.edit().putString("friend", "").apply()
        page = QijianPage.FRIENDS
        message = "已在本机解除配对。"
    }

    private fun checkFree(): Boolean {
        if (game?.position?.winner == null && game != null) {
            message = "已有一局正在进行。"
            page = QijianPage.MATCH
            return false
        }
        if (offer?.status in PENDING) {
            page = QijianPage.INVITE
            return false
        }
        return requireReady()
    }

    private fun inviteFriend() {
        val peer = friend ?: run { page = QijianPage.PAIR; return }
        if (!checkFree()) return
        val current = Offer(token(), QijianInviteType.DIRECT, true, now() + INVITE_TTL, QijianInviteStatus.SENDING, peer)
        offer = current
        page = QijianPage.INVITE
        request(peer, packet("invite", current.id)) { reply ->
            if (offer !== current || current.status != QijianInviteStatus.SENDING) return@request
            current.status = when (reply?.optString("status")) {
                "ok" -> QijianInviteStatus.WAITING
                "busy" -> QijianInviteStatus.BUSY
                else -> QijianInviteStatus.FAILED
            }
        }
    }

    private fun createRoom() {
        if (!checkFree()) return
        offer = Offer(token(), QijianInviteType.ROOM, true, now() + CODE_TTL, QijianInviteStatus.WAITING)
        page = QijianPage.INVITE
    }

    private fun joinRoom(raw: String) {
        val code = decode(raw, ROOM) ?: run { message = codeError(raw, ROOM); return }
        if (code.peer == self) { message = "不能加入自己的房间。"; return }
        if (!checkFree()) return
        offer = Offer(code.token, QijianInviteType.ROOM, false, now() + CODE_TTL, QijianInviteStatus.OPENING, code.peer)
        openUntil = now() + OPEN_TTL
        page = QijianPage.INVITE
        open(offer ?: return)
    }

    private fun acceptOffer() {
        val current = offer ?: return
        if (current.status != QijianInviteStatus.INCOMING || now() >= current.until || !requireReady()) return
        current.status = QijianInviteStatus.OPENING
        openUntil = now() + OPEN_TTL
        open(current)
    }

    private fun open(current: Offer) {
        val peer = current.peer ?: return
        opening = true
        lastOpening = now()
        request(peer, packet(if (current.type == QijianInviteType.ROOM) "join" else "accept", current.id)) { reply ->
            opening = false
            if (offer !== current || current.status != QijianInviteStatus.OPENING || reply == null) return@request
            val position = readPosition(reply, current.id)
            if (position != null) {
                current.status = QijianInviteStatus.STARTED
                replaceGame(Game(current.id, peer, false, current.type, position))
                page = QijianPage.MATCH
            } else current.status = if (reply.optString("status") == "busy") QijianInviteStatus.BUSY else QijianInviteStatus.FAILED
        }
    }

    private fun declineOffer() {
        val current = offer ?: return
        if (current.status != QijianInviteStatus.INCOMING) return
        current.status = QijianInviteStatus.DECLINED
        current.peer?.let { request(it, packet("decline", current.id)) }
    }

    private fun cancelOffer() {
        val current = offer ?: return
        if (current.status !in PENDING || current.status == QijianInviteStatus.OPENING) return
        current.status = QijianInviteStatus.CANCELLED
        current.peer?.let { request(it, packet("cancel", current.id)) }
    }

    private fun submitMove(resign: Boolean) {
        val current = game ?: return
        if (!current.connected || current.pending || current.position.winner != null) return
        val stone = current.myStone
        val old = current.position
        val next = if (resign) old.resign(stone) else old.play(stone, current.candidate ?: return)
        if (next == null) return
        if (current.host) {
            current.position = next
            current.candidate = null
            request(current.peer, snapshot(current, "snapshot")) { if (it?.optString("status") != "ok") missing(current) else seen(current) }
            return
        }
        val frame = packet(if (resign) "resign" else "move", current.id).put("rev", old.revision)
        if (!resign) frame.put("cell", current.candidate)
        current.pending = true
        request(current.peer, frame) { reply ->
            if (game !== current) return@request
            current.pending = false
            current.candidate = null
            val position = reply?.let { readPosition(it, current.id) }
            if (position == null) missing(current) else update(current, position)
        }
    }

    private fun pollGame(current: Game) {
        current.lastCheck = now()
        if (!ready || current.checking) return
        current.checking = true
        request(current.peer, packet(if (current.host) "game_ping" else "sync", current.id)) { reply ->
            if (game !== current) return@request
            current.checking = false
            if (current.host) {
                if (reply?.optString("status") == "ok") seen(current) else missing(current)
            } else {
                val position = reply?.let { readPosition(it, current.id) }
                if (position != null) update(current, position) else missing(current)
            }
        }
    }

    private fun seen(current: Game) {
        current.lastSeen = now()
        current.connected = true
    }

    private fun missing(current: Game) {
        if (game !== current) return
        current.connected = false
        current.candidate = null
    }

    private fun update(current: Game, position: GomokuPosition) {
        if (position.revision >= current.position.revision) {
            if (position.revision > current.position.revision || !current.connected) current.candidate = null
            current.position = position
            seen(current)
        }
    }

    private fun incoming(peer: String, body: JSONObject): JSONObject {
        val kind = body.optString("kind")
        val id = body.optString("id")
        if (kind == "presence") return answer(if (friend == peer) "ok" else "invalid")
        if (!TOKEN.matches(id)) return answer("invalid")
        when (kind) {
            "pair_join" -> {
                val code = pairCode?.takeIf { it.token == id && now() < pairCodeUntil } ?: return answer("invalid")
                if (friend != null && friend != peer) return answer("busy")
                val current = pairing
                if (current != null) return answer(if (current.host && current.peer == peer && current.code.token == id) "ok" else "busy")
                pairing = Pairing(code, peer, true, pairCodeUntil)
                page = QijianPage.PAIR_CONFIRM
                return answer("ok")
            }
            "pair_vote" -> {
                val receipt = pairReceipt
                if (receipt?.peer == peer && receipt.code.token == id && friend == peer) return answer("ok")
                val current = pairing?.takeIf { it.host && it.peer == peer && it.code.token == id && now() < it.until } ?: return answer("invalid")
                current.remote = true
                finishPairIfApproved(current)
                return answer(if (current.confirmed) "ok" else "wait")
            }
            "pair_cancel" -> {
                if (pairing?.peer == peer && pairing?.code?.token == id) { pairing = null; pairCode = null; message = "好友取消了配对请求。" }
                return answer("ok")
            }
            "invite" -> {
                if (friend != peer) return answer("invalid")
                if (game != null && game?.position?.winner == null) return answer("busy")
                val current = offer
                if (current != null && current.status in PENDING) {
                    if (!current.outbound && current.id == id && current.peer == peer) return answer("ok")
                    // Simultaneous direct invitations converge on the smaller authenticated EndpointId.
                    if (!(current.outbound && current.type == QijianInviteType.DIRECT && current.peer == peer && peer < (self ?: ""))) return answer("busy")
                }
                offer = Offer(id, QijianInviteType.DIRECT, false, now() + INVITE_TTL, QijianInviteStatus.INCOMING, peer)
                if (page in setOf(QijianPage.GAMES, QijianPage.DETAIL, QijianPage.FRIENDS, QijianPage.INVITES, QijianPage.INVITE)) page = QijianPage.INVITE
                return answer("ok")
            }
            "join", "accept" -> {
                val type = if (kind == "join") QijianInviteType.ROOM else QijianInviteType.DIRECT
                val active = game
                if (active != null && active.host && active.id == id && active.peer == peer && active.type == type) {
                    seen(active); return snapshot(active)
                }
                if (active != null && active.position.winner == null) return answer("busy")
                val current = offer?.takeIf { it.outbound && it.id == id && it.type == type && now() < it.until &&
                    (it.status == QijianInviteStatus.WAITING || it.status == QijianInviteStatus.SENDING) } ?: return answer("invalid")
                if (type == QijianInviteType.DIRECT && (current.peer != peer || friend != peer)) return answer("invalid")
                current.peer = peer
                current.status = QijianInviteStatus.STARTED
                val match = Game(id, peer, true, type)
                replaceGame(match)
                page = QijianPage.MATCH
                return snapshot(match)
            }
            "cancel", "decline" -> {
                val current = offer
                if (current?.peer == peer && current.id == id && current.status in PENDING &&
                    ((kind == "cancel" && !current.outbound) || (kind == "decline" && current.outbound))) {
                    current.status = if (kind == "cancel") QijianInviteStatus.CANCELLED else QijianInviteStatus.DECLINED
                }
                return answer("ok")
            }
        }
        val active = game?.takeIf { it.id == id && it.peer == peer } ?: run {
            val finished = previousFinish?.takeIf { it.id == id && it.peer == peer }
            return if (finished != null && kind in setOf("sync", "move", "resign")) snapshot(finished) else answer("invalid")
        }
        return when (kind) {
            "snapshot" -> {
                if (active.host) return answer("invalid")
                val next = readPosition(body, id) ?: return answer("invalid")
                update(active, next); answer("ok")
            }
            // A ping is not a confirmed snapshot: the guest stays locked until sync returns.
            "game_ping" -> if (!active.host) answer("ok") else answer("invalid")
            "sync", "move", "resign" -> {
                if (!active.host) return answer("invalid")
                seen(active)
                val pos = active.position
                if (body.optInt("rev", -1) == pos.revision) {
                    val next = when (kind) {
                        "move" -> pos.play(2, body.optInt("cell", -1))
                        "resign" -> pos.resign(2)
                        else -> null
                    }
                    if (next != null) { active.position = next; active.candidate = null }
                }
                snapshot(active)
            }
            else -> answer("invalid")
        }
    }

    private fun publish() {
        val player = self
        mutableState.value = QijianState(page, ready, player, friend, online,
            pairCode?.toString(), pairing?.peer, pairing?.confirmed == true,
            offer?.let {
                val code = if (player != null && it.type == QijianInviteType.ROOM && it.outbound && it.status == QijianInviteStatus.WAITING) Code(ROOM, player, it.id).toString() else null
                QijianInvitation(it.type, it.status, code, it.peer, it.until)
            },
            game?.let {
                val p = it.position
                val result = when (p.winner) { null -> null; 0 -> QijianResult.DRAW; it.myStone -> QijianResult.WIN; else -> QijianResult.LOSS }
                val connection = when {
                    result != null || (ready && it.connected) -> QijianConnection.ONLINE
                    now() - it.lastSeen >= 20_000 -> QijianConnection.LOST
                    else -> QijianConnection.RECONNECTING
                }
                val reason = when {
                    p.resigned == it.myStone -> "你已认输。"
                    p.resigned != null -> "好友已认输。"
                    p.winner == 0 -> "棋盘已下满，双方均未连成五子。"
                    p.winner != null -> "${if (p.winner == 1) "黑" else "白"}棋连成五子或以上。"
                    else -> null
                }
                QijianMatch(p.board, it.myStone, p.turn, p.moves.lastOrNull(), p.winning, result, connection, it.candidate, it.pending, p.moves.size, reason)
            }, message, pairCalling,
        )
    }

    private companion object {
        const val PAIR = "QJ-P1"
        const val ROOM = "QJ-G1"
        const val CODE_TTL = 5 * 60_000L
        const val INVITE_TTL = 30_000L
        const val OPEN_TTL = 60_000L
        val PENDING = setOf(QijianInviteStatus.SENDING, QijianInviteStatus.WAITING, QijianInviteStatus.INCOMING, QijianInviteStatus.OPENING)
        val PEER = Regex("[0-9a-f]{64}")
        val TOKEN = Regex("[0-9a-f]{32}")
        fun now() = System.currentTimeMillis()
        fun token() = UUID.randomUUID().toString().replace("-", "")
        fun packet(kind: String, id: String = "") = JSONObject().put("kind", kind).put("id", id)
        fun answer(status: String) = JSONObject().put("status", status)
        fun parse(text: String) = runCatching { JSONObject(text) }.getOrNull()
        fun decode(text: String, prefix: String): Code? {
            if (text.length > 256) return null
            val parts = text.trim().split('.')
            if (parts.size != 3 || parts[0] != prefix || !PEER.matches(parts[1]) || !TOKEN.matches(parts[2])) return null
            return Code(prefix, parts[1], parts[2])
        }
        fun codeError(text: String, expected: String): String = when {
            expected == PAIR && text.trimStart().startsWith("$ROOM.") -> "这是游戏邀请码，请在加入好友房间时使用。"
            expected == ROOM && text.trimStart().startsWith("$PAIR.") -> "这是配对码，请在添加好友时使用。"
            else -> if (expected == PAIR) "配对码无效，请核对后重试。" else "游戏邀请码无效，请核对后重试。"
        }
        fun snapshot(game: Game, kind: String = "position"): JSONObject = packet(kind, game.id)
            .put("moves", JSONArray(game.position.moves)).put("resigned", game.position.resigned ?: 0)
        fun readPosition(body: JSONObject, id: String): GomokuPosition? {
            if (body.optString("kind") !in setOf("position", "snapshot") || body.optString("id") != id) return null
            val array = body.optJSONArray("moves")?.takeIf { it.length() <= GomokuPosition.CELLS } ?: return null
            val resigned = body.optInt("resigned", -1).takeIf { it in 0..2 } ?: return null
            return GomokuPosition.restore(List(array.length()) { array.optInt(it, -1) }, resigned.takeIf { it != 0 })
        }
    }
}
