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
import kotlinx.coroutines.ensureActive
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

    private var selectedGame = BoardGame.GOMOKU
    private var selectedDifficulty = AiDifficulty.NORMAL

    private class AiGame(var position: BoardPosition, val difficulty: AiDifficulty) {
        var candidate: Int? = null
    }
    private var aiGame: AiGame? = null
    private var aiJob: Job? = null

    private data class Pairing(
        val code: QijianCode, val peer: String, val host: Boolean, val until: Long,
        var confirmed: Boolean = false, var remote: Boolean = false,
    )
    private var pairCode: QijianCode? = null
    private var pairCodeUntil = 0L
    private var pairing: Pairing? = null
    private var pairReceipt: Pairing? = null
    private var pairCalling = false
    private var lastPairPoll = 0L

    private data class Offer(
        val id: String, val type: QijianInviteType, val outbound: Boolean, val until: Long,
        val game: BoardGame, var status: QijianInviteStatus, var peer: String? = null,
    )
    private var offer: Offer? = null
    private var opening = false
    private var lastOpening = 0L
    private var openUntil = 0L

    private data class Game(
        val id: String, val peer: String, val host: Boolean, val type: QijianInviteType,
        var position: BoardPosition,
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
        aiJob?.cancel()
        aiGame = null
    }

    private fun onAiPage() = page == QijianPage.AI_SETUP || (page == QijianPage.MATCH && aiGame != null)

    private fun startAi(boardGame: BoardGame, difficulty: AiDifficulty) {
        if (!checkIdle()) return
        aiJob?.cancel()
        aiGame = AiGame(BoardPosition.initial(boardGame), difficulty)
        selectedGame = boardGame
        selectedDifficulty = difficulty
        page = QijianPage.MATCH
    }

    private fun submitAiMove(current: AiGame, resign: Boolean) {
        val position = current.position
        val next = if (resign) position.resign(HUMAN_STONE) else position.play(HUMAN_STONE, current.candidate ?: return)
        if (next == null) return
        current.position = next
        current.candidate = null
        if (resign) {
            aiJob?.cancel()
        } else if (next.winner == null && next.turn == AI_STONE) {
            aiJob = viewModelScope.launch {
                // A Reversi pass may give the AI more than one turn in a row.
                while (current.position.winner == null && current.position.turn == AI_STONE) {
                    val before = current.position
                    delay(320)
                    val move = withContext(Dispatchers.Default) {
                        BoardAi.chooseMove(before, current.difficulty, checkCancelled = { ensureActive() })
                    } ?: break
                    if (aiGame !== current || current.position !== before) break
                    current.position = checkNotNull(before.play(AI_STONE, move))
                    publish()
                }
            }
        }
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
            is QijianAction.OpenGame -> { selectedGame = action.game; page = QijianPage.DETAIL }
            is QijianAction.OpenAiSetup -> if (checkIdle()) {
                selectedGame = action.game
                page = QijianPage.AI_SETUP
            }
            is QijianAction.SetAiDifficulty -> if (page == QijianPage.AI_SETUP) selectedDifficulty = action.difficulty
            QijianAction.StartAi -> if (page == QijianPage.AI_SETUP) startAi(selectedGame, selectedDifficulty)
            is QijianAction.EnterPair -> enterPair(action.code)
            is QijianAction.JoinRoom -> joinRoom(action.code)
            is QijianAction.Select -> if (page == QijianPage.MATCH) {
                val index = action.index
                val local = aiGame
                if (action.confirmIfSelected && index != null && index == selectedMove()) {
                    submitMove(false)
                } else if (local != null) {
                    if (local.position.turn == HUMAN_STONE && (index == null || index in local.position.legalMoves)) local.candidate = index
                } else {
                    game?.takeIf {
                        it.connected && !it.pending && it.position.turn == it.myStone && (index == null || index in it.position.legalMoves)
                    }?.candidate = index
                }
            }
            QijianAction.GeneratePairCode -> generatePair()
            QijianAction.ConfirmPair -> confirmPair()
            QijianAction.CancelPair -> cancelPair()
            QijianAction.Unpair -> unpair()
            is QijianAction.Invite -> inviteFriend(action.game)
            is QijianAction.CreateRoom -> createRoom(action.game)
            QijianAction.Accept -> acceptOffer()
            QijianAction.Decline -> declineOffer()
            QijianAction.CancelInvite -> cancelOffer()
            is QijianAction.Play -> if (page == QijianPage.MATCH && action.index == selectedMove()) submitMove(false)
            QijianAction.Resign -> submitMove(true)
            QijianAction.Retry -> {
                game?.let { it.lastSeen = now(); it.lastCheck = 0; pollGame(it) }
                retryTransportAt = 0
                connect()
            }
            QijianAction.Rematch -> {
                val local = aiGame
                if (local != null) {
                    if (local.position.winner != null) startAi(local.position.game, local.difficulty)
                } else {
                    game?.takeIf { it.position.winner != null }?.let {
                        if (it.peer == friend && online) inviteFriend(it.position.game) else createRoom(it.position.game)
                    }
                }
            }
            QijianAction.ClearMessage -> message = null
        }
        publish()
    }

    private fun loadFriend(): String? {
        if (prefs.contains("friend")) return prefs.getString("friend", null)?.takeIf(QijianCode.PEER::matches)
        // Migrate an authenticated diagnostic pairing on the same configured relay only.
        val legacy = app.getSharedPreferences("paired-device-v1", 0)
        if (legacy.getString("relay", null)?.trimEnd('/') != DEFAULT_RELAY) return null
        return legacy.getString("id", null)?.takeIf(QijianCode.PEER::matches)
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
                if (!onAiPage()) message = "无法加载联机库，请检查 APK 架构。"
            } catch (_: Exception) {
                if (!onAiPage()) message = "无法连接棋室，稍后会自动重试。"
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
            "error" -> if (!onAiPage()) message = "中继暂不可达，正在重试。"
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
        pairCode = QijianCode(self ?: return, token())
        pairCodeUntil = now() + CODE_TTL
        page = QijianPage.PAIR
    }

    private fun enterPair(raw: String) {
        val code = QijianCode.parse(raw)?.takeIf { it.game == null } ?: run {
            message = QijianCode.error(raw, pairing = true)
            return
        }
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

    private fun hasLiveMatch() = game?.position?.let { it.winner == null } == true ||
        aiGame?.position?.let { it.winner == null } == true

    private fun checkFree() = checkIdle() && requireReady()

    private fun checkIdle(): Boolean {
        if (hasLiveMatch()) {
            message = "已有一局正在进行。"
            page = QijianPage.MATCH
            return false
        }
        if (offer?.status in PENDING) {
            page = QijianPage.INVITE
            return false
        }
        return true
    }

    private fun inviteFriend(game: BoardGame) {
        val peer = friend ?: run { page = QijianPage.PAIR; return }
        if (!checkFree()) return
        val current = Offer(token(), QijianInviteType.DIRECT, true, now() + INVITE_TTL, game, QijianInviteStatus.SENDING, peer)
        offer = current
        page = QijianPage.INVITE
        // Older builds only understand Gomoku; don't let them display new games as Gomoku.
        val kind = if (game == BoardGame.GOMOKU) "invite" else "game_invite"
        request(peer, gamePacket(kind, current.id, game)) { reply ->
            if (offer !== current || current.status != QijianInviteStatus.SENDING) return@request
            current.status = when (reply?.optString("status")) {
                "ok" -> QijianInviteStatus.WAITING
                "busy" -> QijianInviteStatus.BUSY
                else -> QijianInviteStatus.FAILED
            }
        }
    }

    private fun createRoom(game: BoardGame) {
        if (!checkFree()) return
        offer = Offer(token(), QijianInviteType.ROOM, true, now() + CODE_TTL, game, QijianInviteStatus.WAITING)
        page = QijianPage.INVITE
    }

    private fun joinRoom(raw: String) {
        val code = QijianCode.parse(raw)
        val game = code?.game
        if (code == null || game == null) { message = QijianCode.error(raw, pairing = false); return }
        if (code.peer == self) { message = "不能加入自己的房间。"; return }
        if (!checkFree()) return
        offer = Offer(code.token, QijianInviteType.ROOM, false, now() + CODE_TTL, game, QijianInviteStatus.OPENING, code.peer)
        openUntil = now() + OPEN_TTL
        page = QijianPage.INVITE
        open(offer ?: return)
    }

    private fun acceptOffer() {
        val current = offer ?: return
        if (current.status != QijianInviteStatus.INCOMING || now() >= current.until || hasLiveMatch() || !requireReady()) return
        current.status = QijianInviteStatus.OPENING
        openUntil = now() + OPEN_TTL
        open(current)
    }

    private fun open(current: Offer) {
        val peer = current.peer ?: return
        opening = true
        lastOpening = now()
        val kind = if (current.type == QijianInviteType.ROOM) "join" else "accept"
        request(peer, gamePacket(kind, current.id, current.game)) { reply ->
            opening = false
            if (offer !== current || current.status != QijianInviteStatus.OPENING || reply == null) return@request
            val position = readPosition(reply, current.id, current.game)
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
        current.peer?.let { request(it, gamePacket("decline", current.id, current.game)) }
    }

    private fun cancelOffer() {
        val current = offer ?: return
        if (current.status !in PENDING || current.status == QijianInviteStatus.OPENING) return
        current.status = QijianInviteStatus.CANCELLED
        current.peer?.let { request(it, gamePacket("cancel", current.id, current.game)) }
    }

    private fun selectedMove(): Int? {
        val local = aiGame
        return if (local != null) local.candidate else game?.candidate
    }

    private fun submitMove(resign: Boolean) {
        aiGame?.let { submitAiMove(it, resign); return }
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
        val frame = gamePacket(if (resign) "resign" else "move", current.id, old.game).put("rev", old.revision)
        if (!resign) frame.put("cell", current.candidate)
        current.pending = true
        request(current.peer, frame) { reply ->
            if (game !== current) return@request
            current.pending = false
            current.candidate = null
            val position = reply?.let { readPosition(it, current.id, current.position.game) }
            if (position == null) missing(current) else update(current, position)
        }
    }

    private fun pollGame(current: Game) {
        current.lastCheck = now()
        if (!ready || current.checking) return
        current.checking = true
        val kind = if (current.host) "game_ping" else "sync"
        request(current.peer, gamePacket(kind, current.id, current.position.game)) { reply ->
            if (game !== current) return@request
            current.checking = false
            if (current.host) {
                if (reply?.optString("status") == "ok") seen(current) else missing(current)
            } else {
                val position = reply?.let { readPosition(it, current.id, current.position.game) }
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

    private fun update(current: Game, position: BoardPosition) {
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
        if (!QijianCode.TOKEN.matches(id)) return answer("invalid")
        when (kind) {
            "pair_join" -> {
                val code = pairCode?.takeIf { it.token == id && now() < pairCodeUntil } ?: return answer("invalid")
                if (friend != null && friend != peer) return answer("busy")
                val current = pairing
                if (current != null) return answer(if (current.host && current.peer == peer && current.code.token == id) "ok" else "busy")
                pairing = Pairing(code, peer, true, pairCodeUntil)
                if (!onAiPage()) page = QijianPage.PAIR_CONFIRM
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
            "invite", "game_invite" -> {
                if (friend != peer) return answer("invalid")
                val boardGame = readGame(body) ?: return answer("invalid")
                if ((kind == "invite") != (boardGame == BoardGame.GOMOKU)) return answer("invalid")
                if (hasLiveMatch()) return answer("busy")
                val current = offer
                if (current != null && current.status in PENDING) {
                    if (!current.outbound && current.id == id && current.peer == peer) {
                        return answer(if (current.game == boardGame) "ok" else "invalid")
                    }
                    // Simultaneous direct invitations converge on the smaller authenticated EndpointId.
                    if (!(current.outbound && current.type == QijianInviteType.DIRECT && current.peer == peer && peer < (self ?: ""))) return answer("busy")
                }
                offer = Offer(id, QijianInviteType.DIRECT, false, now() + INVITE_TTL, boardGame, QijianInviteStatus.INCOMING, peer)
                if (page in setOf(QijianPage.GAMES, QijianPage.DETAIL, QijianPage.FRIENDS, QijianPage.INVITES, QijianPage.INVITE)) page = QijianPage.INVITE
                return answer("ok")
            }
            "join", "accept" -> {
                val type = if (kind == "join") QijianInviteType.ROOM else QijianInviteType.DIRECT
                val boardGame = readGame(body) ?: return answer("invalid")
                val active = game
                if (active != null && active.host && active.id == id && active.peer == peer && active.type == type) {
                    if (boardGame != active.position.game) return answer("invalid")
                    seen(active); return snapshot(active)
                }
                if (hasLiveMatch()) return answer("busy")
                val current = offer?.takeIf { it.outbound && it.id == id && it.type == type && it.game == boardGame && now() < it.until &&
                    (it.status == QijianInviteStatus.WAITING || it.status == QijianInviteStatus.SENDING) } ?: return answer("invalid")
                if (type == QijianInviteType.DIRECT && (current.peer != peer || friend != peer)) return answer("invalid")
                current.peer = peer
                current.status = QijianInviteStatus.STARTED
                val match = Game(id, peer, true, type, BoardPosition.initial(boardGame))
                replaceGame(match)
                page = QijianPage.MATCH
                return snapshot(match)
            }
            "cancel", "decline" -> {
                val current = offer
                if (current?.peer == peer && current.id == id && current.status in PENDING && current.game == readGame(body) &&
                    ((kind == "cancel" && !current.outbound) || (kind == "decline" && current.outbound))) {
                    current.status = if (kind == "cancel") QijianInviteStatus.CANCELLED else QijianInviteStatus.DECLINED
                }
                return answer("ok")
            }
        }
        val boardGame = readGame(body) ?: return answer("invalid")
        val active = game?.takeIf { it.id == id && it.peer == peer && it.position.game == boardGame } ?: run {
            val finished = previousFinish?.takeIf { it.id == id && it.peer == peer && it.position.game == boardGame }
            return if (finished != null && kind in setOf("sync", "move", "resign")) snapshot(finished) else answer("invalid")
        }
        return when (kind) {
            "snapshot" -> {
                if (active.host) return answer("invalid")
                val next = readPosition(body, id, boardGame) ?: return answer("invalid")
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
                        "move" -> (body.opt("cell") as? Int)?.let { pos.play(2, it) }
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
                val code = if (player != null && it.type == QijianInviteType.ROOM && it.outbound && it.status == QijianInviteStatus.WAITING) {
                    QijianCode(player, it.id, it.game).toString()
                } else null
                QijianInvitation(it.game, it.type, it.status, code, it.peer, it.until)
            },
            aiGame?.let { it.position.toMatch(HUMAN_STONE, QijianConnection.LOCAL, it.candidate, difficulty = it.difficulty) }
                ?: game?.let {
                    val connection = when {
                        it.position.winner != null || (ready && it.connected) -> QijianConnection.ONLINE
                        now() - it.lastSeen >= 20_000 -> QijianConnection.LOST
                        else -> QijianConnection.RECONNECTING
                    }
                    it.position.toMatch(it.myStone, connection, it.candidate, it.pending)
                },
            message, pairCalling, selectedGame, selectedDifficulty,
        )
    }

    private fun BoardPosition.toMatch(
        myStone: Int,
        connection: QijianConnection,
        candidate: Int?,
        pending: Boolean = false,
        difficulty: AiDifficulty? = null,
    ): QijianMatch {
        val result = when (winner) {
            null -> null
            0 -> QijianResult.DRAW
            myStone -> QijianResult.WIN
            else -> QijianResult.LOSS
        }
        val reason = when {
            resigned == myStone -> "你已认输。"
            resigned != null -> "好友已认输。"
            winner == null -> null
            game == BoardGame.REVERSI -> "双方均无合法落点，按场上棋子数结算。"
            game == BoardGame.TIC_TAC_TOE -> when (winner) {
                0 -> "棋盘已下满，双方均未连成三子。"
                1 -> "叉方连成三子。"
                else -> "圈方连成三子。"
            }
            game == BoardGame.CONNECT_FOUR -> if (winner == 0) "棋盘已下满，双方均未连成四子。"
                else "${if (winner == 1) "红" else "黄"}方连成四子。"
            game == BoardGame.XIANGQI -> when (xiangqiEnd) {
                XiangqiEnd.CHECKMATE -> "将死，${if (winner == 1) "红" else "黑"}方获胜。"
                XiangqiEnd.STALEMATE -> "困毙，无合法走法的一方判负。"
                XiangqiEnd.REPETITION -> "同一局面第三次出现，判和。"
                XiangqiEnd.PERPETUAL_CHECK -> "单方长将，长将方判负。"
                XiangqiEnd.MOVE_LIMIT -> "达到棋局步数上限，判和。"
                null -> null
            }
            winner == 0 -> "棋盘已下满，双方均未连成五子。"
            else -> "${if (winner == 1) "黑" else "白"}棋连成五子或以上。"
        }
        return QijianMatch(game, board, legalMoves, passed, myStone, turn, moves.lastOrNull(),
            winning, result, connection, candidate, pending, moves.size, reason, difficulty, inCheck)
    }

    private companion object {
        const val HUMAN_STONE = 1
        const val AI_STONE = 2
        const val CODE_TTL = 5 * 60_000L
        const val INVITE_TTL = 30_000L
        const val OPEN_TTL = 60_000L
        val PENDING = setOf(QijianInviteStatus.SENDING, QijianInviteStatus.WAITING, QijianInviteStatus.INCOMING, QijianInviteStatus.OPENING)
        fun now() = System.currentTimeMillis()
        fun token() = UUID.randomUUID().toString().replace("-", "")
        fun packet(kind: String, id: String = "") = JSONObject().put("kind", kind).put("id", id)
        fun gamePacket(kind: String, id: String, game: BoardGame) = packet(kind, id).put("game", game.wireId)
        fun answer(status: String) = JSONObject().put("status", status)
        fun parse(text: String) = runCatching { JSONObject(text) }.getOrNull()

        // Only messages from legacy Gomoku may omit the game. An explicit unknown value never falls back.
        fun readGame(body: JSONObject): BoardGame? = if (!body.has("game")) BoardGame.GOMOKU
            else (body.opt("game") as? String)?.let(BoardGame::fromWire)

        fun snapshot(game: Game, kind: String = "position"): JSONObject = gamePacket(kind, game.id, game.position.game)
            .put("moves", JSONArray(game.position.moves)).put("resigned", game.position.resigned ?: 0)
        fun readPosition(body: JSONObject, id: String, game: BoardGame): BoardPosition? {
            if (body.optString("kind") !in setOf("position", "snapshot") || body.optString("id") != id || readGame(body) != game) return null
            val array = body.optJSONArray("moves")?.takeIf { it.length() <= game.maxMoves } ?: return null
            val resigned = (body.opt("resigned") as? Int)?.takeIf { it in 0..2 } ?: return null
            val moves = List(array.length()) { array.opt(it) as? Int ?: return null }
            return BoardPosition.restore(game, moves, resigned.takeIf { it != 0 })
        }
    }
}
