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
    private var relayAddress = prefs.getString("relayAddress", null)?.let(::parseRelayAddress)
    private val friends = QijianFriends(emptySet())
    private var selectedFriendId: String? = null
    private var ready = false
    private var foreground = false
    private var worker: Job? = null
    private var handle = 0L
    private var retryTransportAt = 0L
    private var reconnectRequested = false
    private var relayError: String? = null
    private val calls = mutableMapOf<String, (JSONObject?) -> Unit>()

    private var selectedGame = BoardGame.GOMOKU
    private var selectedDifficulty = AiDifficulty.NORMAL

    private class AiGame(initial: BoardPosition, val difficulty: AiDifficulty) {
        val table = BoardTable(initial, HUMAN_STONE, host = true, solo = true)
        val position get() = table.position
        var candidate: Int? = null
    }
    private var aiGame: AiGame? = null
    private var aiJob: Job? = null

    private class FootballBrain(val session: FootballSession, val difficulty: AiDifficulty)
    private var footballAi: FootballBrain? = null
    private var footballAiJob: Job? = null
    // The kickoff alternates between matches; the host decides and the guest reads it from the snapshot.
    private var footballFirst = 1

    private data class Pairing(
        val code: QijianCode, val peer: String, val host: Boolean, val until: Long,
        var confirmed: Boolean = false, var remote: Boolean = false,
    )
    private var pairCode: QijianCode? = null
    private var pairCodeUntil = 0L
    private var pairing: Pairing? = null
    private val pairReceipts = mutableMapOf<String, Pairing>()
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

    private class Game(
        val id: String, val peer: String, val host: Boolean, val type: QijianInviteType,
        val myStone: Int,
        initial: BoardPosition,
        var candidate: Int? = null,
        var pending: Boolean = false,
        var lastSeen: Long = now(),
        var connected: Boolean = true,
        var lastCheck: Long = 0,
        var checking: Boolean = false,
    ) {
        val table = BoardTable(initial, myStone, host, matchId = id)
        val position get() = table.position
    }
    private var game: Game? = null
    // Keep one final snapshot available if a rematch starts before the guest syncs.
    private var previousFinish: Game? = null

    private data class FootballGame(
        val id: String, val peer: String, val host: Boolean, val type: QijianInviteType,
        val session: FootballSession,
        var pending: Boolean = false,
        var lastSeen: Long = now(),
        var connected: Boolean = true,
        var lastCheck: Long = 0,
        var checking: Boolean = false,
        var sentReveal: Int = 0,
    )
    private var footballGame: FootballGame? = null
    private var previousFootball: FootballGame? = null

    private val talk = QijianTalk()
    private var largeTalk = prefs.getBoolean("largeTalk", true)

    private fun replaceGame(next: Game) {
        talk.clear()
        previousFinish = game?.takeIf { it.host && it.position.winner != null }
        game = next
        aiJob?.cancel()
        aiGame = null
        footballAiJob?.cancel()
        footballAi = null
        footballGame = null
        previousFootball = null
    }

    private fun replaceFootball(next: FootballGame) {
        talk.clear()
        previousFootball = footballGame?.takeIf { it.host && it.session.over }
        footballGame = next
        aiJob?.cancel()
        aiGame = null
        game = null
        previousFinish = null
    }

    private fun onAiPage() = page == QijianPage.AI_SETUP ||
        (page == QijianPage.MATCH && (aiGame != null || footballAi != null))

    private fun startAi(boardGame: BoardGame, difficulty: AiDifficulty) {
        if (!checkIdle()) return
        talk.clear()
        aiJob?.cancel()
        if (boardGame == BoardGame.FOOTBALL) {
            footballAiJob?.cancel()
            footballAi = FootballBrain(FootballSession(token(), 1, footballFirst), difficulty)
            footballFirst = 3 - footballFirst
            footballGame = null
            previousFootball = null
            game = null
            previousFinish = null
            aiGame = null
        } else {
            footballAiJob?.cancel()
            footballAi = null
            footballGame = null
            previousFootball = null
            aiGame = AiGame(BoardPosition.initial(boardGame), difficulty)
        }
        selectedGame = boardGame
        selectedDifficulty = difficulty
        page = QijianPage.MATCH
    }

    private fun submitAiMove(current: AiGame, resign: Boolean) {
        val applied = if (resign) current.table.resign(HUMAN_STONE)
            else current.table.play(HUMAN_STONE, current.candidate ?: return)
        if (!applied) return
        current.candidate = null
        if (resign) {
            aiJob?.cancel()
        } else if (current.table.aiToMove) {
            aiJob = viewModelScope.launch {
                // Passes, completing boxes and sowing into a store can all keep the same player on turn.
                while (current.table.aiToMove) {
                    val before = current.position
                    delay(320)
                    val move = withContext(Dispatchers.Default) {
                        BoardAi.chooseMove(before, current.difficulty, checkCancelled = { ensureActive() })
                    } ?: break
                    if (aiGame !== current || current.position !== before) break
                    check(current.table.play(AI_STONE, move))
                    publish()
                }
            }
        }
    }

    init {
        restoreFriends()
        publish()
        viewModelScope.launch {
            while (isActive) {
                if (foreground) tick()
                delay(500)
            }
        }
    }

    /** The AI answers from the public position only, so it never sees the command just locked. */
    private fun settleFootballAi(current: FootballBrain) {
        footballAiJob?.cancel()
        footballAiJob = viewModelScope.launch {
            val before = current.session.position
            delay(320)
            val command = withContext(Dispatchers.Default) {
                FootballAi.choose(before, FootballRules.other(current.session.seat), current.difficulty,
                    checkCancelled = { ensureActive() })
            } ?: return@launch
            if (footballAi !== current || current.session.position !== before) return@launch
            if (current.session.settleLocally(command)) advance(current.session)
            publish()
        }
    }

    /** The reveal is a local presentation, so a settled round never blocks the next command. */
    private fun advance(session: FootballSession) {
        if (session.phase == FootballPhase.REVEAL) session.next()
    }

    fun setForeground(active: Boolean, keepMatchTransport: Boolean = false) {
        foreground = active
        if (active) {
            retryTransportAt = 0
            game?.lastCheck = 0
            footballGame?.lastCheck = 0
            val current = worker
            if (current != null && !current.isActive) reconnectRequested = true
            connect()
        } else if (keepMatchTransport && liveOnline()) {
            // Keep the same iroh endpoint while an in-memory game is suspended. It can
            // follow network changes; rebinding on every brief background hop breaks that continuity.
            friends.resetPresence()
            pairCalling = false
            calls.clear()
            pauseGame()
        } else {
            reconnectRequested = false
            worker?.cancel()
            transportDown()
        }
        publish()
    }

    suspend fun awaitStopped() { worker?.join() }

    fun dispatch(action: QijianAction) {
        // The page reports these on its own; only what the player does dismisses a message.
        if (action != QijianAction.ClearMessage && action !is QijianAction.TalkPlayed) message = null
        when (action) {
            is QijianAction.Navigate -> page = action.page
            is QijianAction.SetRelay -> setRelay(action.address)
            QijianAction.RetryRelay -> retryRelay()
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
                    if (index == null || local.table.canPlay(HUMAN_STONE, index)) local.candidate = index
                } else {
                    game?.takeIf {
                        it.connected && !it.pending && (index == null || it.table.canPlay(it.myStone, index))
                    }?.candidate = index
                }
            }
            is QijianAction.PlacePlane, QijianAction.ShuffleFleet, QijianAction.UndoPlane, QijianAction.LockFleet -> {
                val table = aiGame?.table ?: game?.table
                val hangar = table?.hangar
                if (page == QijianPage.MATCH && hangar != null && !hangar.locked && table.position.winner == null) {
                    when (action) {
                        is QijianAction.PlacePlane -> hangar.place(action.head, action.direction)
                        QijianAction.ShuffleFleet -> hangar.shuffle()
                        QijianAction.UndoPlane -> hangar.undo()
                        else -> {
                            hangar.lock()
                            if (hangar.locked && aiGame == null) game?.let { pollGame(it) }
                        }
                    }
                }
            }
            QijianAction.GeneratePairCode -> generatePair()
            QijianAction.ConfirmPair -> confirmPair()
            QijianAction.CancelPair -> cancelPair()
            is QijianAction.OpenFriend -> if (action.peer in friends) {
                selectedFriendId = action.peer
                page = QijianPage.FRIEND_DETAIL
            }
            is QijianAction.Unpair -> unpair(action.peer)
            is QijianAction.Invite -> inviteFriend(action.game, action.peer)
            is QijianAction.CreateRoom -> createRoom(action.game)
            QijianAction.Accept -> acceptOffer()
            QijianAction.Decline -> declineOffer()
            QijianAction.CancelInvite -> cancelOffer()
            is QijianAction.Play -> if (page == QijianPage.MATCH && action.index == selectedMove()) submitMove(false)
            QijianAction.Resign -> submitMove(true)
            QijianAction.Retry -> {
                game?.let { it.lastSeen = now(); it.lastCheck = 0; pollGame(it) }
                footballGame?.let { it.lastSeen = now(); it.lastCheck = 0; pollFootball(it) }
                retryTransportAt = 0
                connect()
            }
            QijianAction.Rematch -> {
                val local = aiGame
                val football = footballAi
                val live = footballGame
                when {
                    football != null -> if (football.session.over) startAi(BoardGame.FOOTBALL, football.difficulty)
                    live != null -> if (live.session.over) {
                        if (friends.reachable(live.peer)) inviteFriend(BoardGame.FOOTBALL, live.peer) else createRoom(BoardGame.FOOTBALL)
                    }
                    local != null -> if (local.position.winner != null) startAi(local.position.game, local.difficulty)
                    else -> game?.takeIf { it.position.winner != null }?.let {
                        if (friends.reachable(it.peer)) inviteFriend(it.position.game, it.peer) else createRoom(it.position.game)
                    }
                }
            }
            QijianAction.ClearMessage -> message = null
            is QijianAction.Say -> if (page == QijianPage.MATCH) say(action.line)
            is QijianAction.TalkPlayed -> talk.played(action.id)
            is QijianAction.SetLargeTalk -> {
                largeTalk = action.large
                prefs.edit().putBoolean("largeTalk", largeTalk).apply()
            }
            is QijianAction.FootballPick -> if (page == QijianPage.MATCH) footballSession()?.pick(action.kind)
            is QijianAction.FootballTarget -> if (page == QijianPage.MATCH) footballSession()?.target(action.value)
            QijianAction.FootballLock -> if (page == QijianPage.MATCH) lockFootball()
        }
        publish()
    }

    private data class Online(val id: String, val peer: String, val game: BoardGame, val reachable: Boolean)

    /** The match on screen, live or just finished. A finished one is no longer polled, so its last state says nothing. */
    private fun online(): Online? = if (aiGame != null || footballAi != null) null
        else game?.let { Online(it.id, it.peer, it.position.game, it.connected || it.position.winner != null) }
            ?: footballGame?.let { Online(it.id, it.peer, BoardGame.FOOTBALL, it.connected || it.session.over) }

    private fun canTalk() = ready && online()?.reachable == true

    private fun say(line: TalkLine) {
        if (!canTalk()) return
        val match = online() ?: return
        val ticket = talk.say(line, now()) ?: return
        request(match.peer, gamePacket("say", match.id, match.game).put("line", line.wireId)) { reply ->
            when (reply?.optString("status")) {
                "ok" -> talk.delivered(ticket)
                "gone" -> talk.failed(ticket, "好友已离开")
                // Older builds reject the whole frame, newer ones a line they do not have yet.
                "invalid" -> talk.failed(ticket, "好友需更新棋间")
                else -> talk.failed(ticket, UNSENT)
            }
        }
    }

    private fun footballSession() = footballAi?.session ?: footballGame?.session

    private fun lockFootball() {
        val local = footballAi
        if (local != null) {
            if (local.session.lock()) settleFootballAi(local)
            return
        }
        val current = footballGame ?: return
        if (!current.connected || current.pending || current.session.over) return
        if (!current.session.lock()) return
        sendFootball(current)
    }

    private fun restoreFriends() {
        val saved = prefs.getStringSet("friends", null)
        val previous = prefs.getString("friend", null)
        // Import an authenticated diagnostic pairing only on the same locally configured relay.
        val legacy = app.getSharedPreferences("paired-device-v1", 0)
        val diagnostic = legacy.getString("id", null).takeIf {
            relayAddress != null && legacy.getString("relay", null)?.let(::parseRelayAddress) == relayAddress
        }
        val ids = friendIds(saved, previous, diagnostic)
        ids.forEach(friends::add)
        if (saved == null && (previous != null || ids.isNotEmpty())) saveFriends()
    }

    private fun saveFriends() {
        prefs.edit().putStringSet("friends", friends.ids).apply()
    }

    private fun canChangeRelay() = !liveOnline() && offer?.status !in PENDING && pairing == null && !pairCalling

    private fun setRelay(input: String?) {
        if (!canChangeRelay()) { message = "请先结束联机对局、邀请或配对。"; return }
        val next = if (input == null) null else parseRelayAddress(input) ?: run {
            message = "请输入 HTTPS 中继根地址，不含路径、账号或参数。"
            return
        }
        if (next != relayAddress) {
            relayAddress = next
            prefs.edit().putString("relayAddress", next).apply()
            if (!prefs.contains("friends")) restoreFriends()
            pairCode = null
            pairReceipts.clear()
            val current = worker
            reconnectRequested = current != null && next != null
            current?.cancel()
            transportDown()
        }
        relayError = null
        retryTransportAt = 0
        connect()
        message = if (next == null) "已清除中继地址，仍可以离线下棋。" else "已保存中继地址。"
    }

    private fun retryRelay() {
        if (relayAddress == null || !foreground || ready) return
        if (!canChangeRelay()) { message = "请先结束联机对局、邀请或配对。"; return }
        relayError = null
        retryTransportAt = 0
        val current = worker
        if (current == null) {
            reconnectRequested = false
            connect()
        } else {
            reconnectRequested = true
            current.cancel()
        }
    }

    private fun relayFailure(detail: String?): String =
        if (detail?.contains("超时") == true) RELAY_TIMEOUT else RELAY_START_FAILED

    private fun reportRelayFailure(failure: String) {
        relayError = failure
        if (!onAiPage() && page != QijianPage.RELAY) message = failure
    }

    private fun connect() {
        val relay = relayAddress ?: return
        if (!foreground || worker != null || now() < retryTransportAt) return
        reconnectRequested = false
        worker = viewModelScope.launch {
            var current = 0L
            try {
                withContext(Dispatchers.IO) {
                    val key = DeviceIdentity.load(app)
                    try { current = NativeTransport.startPlay(key, relay, false) }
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
                reportRelayFailure(RELAY_LIBRARY_FAILED)
            } catch (error: Exception) {
                reportRelayFailure(relayFailure(error.message))
            } finally {
                val cancelled = !isActive
                withContext(NonCancellable) {
                    try {
                        if (current != 0L) withContext(Dispatchers.IO) { NativeTransport.closePlay(current) }
                    } catch (_: LinkageError) {
                        relayError = RELAY_LIBRARY_FAILED
                    } catch (error: Exception) {
                        relayError = relayFailure(error.message)
                    } finally {
                        val requested = reconnectRequested
                        reconnectRequested = false
                        worker = null
                        transportDown()
                        retryTransportAt = if (!requested && relayAddress == relay && !cancelled) now() + 3_000 else 0
                        publish()
                        if (requested && foreground && relayAddress != null && !ready) connect()
                    }
                }
            }
        }
    }

    private fun transportDown() {
        handle = 0
        ready = false
        friends.resetPresence()
        calls.clear()
        pairCalling = false
        opening = false
        offer?.takeIf { it.status == QijianInviteStatus.SENDING }?.status = QijianInviteStatus.FAILED
        pauseGame()
    }

    private fun pauseGame() {
        game?.let { it.checking = false; it.pending = false; it.candidate = null; it.connected = false }
        footballGame?.let { it.checking = false; it.pending = false; it.connected = false }
        talk.interrupted(UNSENT)
    }

    private fun receive(event: JSONObject) {
        if (handle == 0L) return
        if (!foreground) {
            when (event.optString("type")) {
                "incoming" -> NativeTransport.playReply(handle, event.getLong("inbound"), answer("offline").toString())
                "reply", "unreachable" -> calls.remove(event.optString("id"))
                "ready" -> {
                    self = event.getString("peer")
                    ready = true
                    if (message == relayError) message = null
                    relayError = null
                }
                "error" -> relayError = relayFailure(event.optString("message"))
            }
            return
        }
        when (event.optString("type")) {
            "ready" -> {
                self = event.getString("peer")
                ready = true
                if (message == relayError) message = null
                relayError = null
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
            "error" -> {
                val failure = relayFailure(event.optString("message"))
                reportRelayFailure(failure)
            }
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
        talk.tick(time, visible = page == QijianPage.MATCH)
        connect()
        if (pairCode != null && time >= pairCodeUntil) pairCode = null
        pairing?.takeIf { time >= it.until }?.let { pairing = null; message = "配对请求已过期。" }
        pairReceipts.values.removeAll { time >= it.until }
        offer?.let {
            if (it.status in PENDING && time >= if (it.status == QijianInviteStatus.OPENING) openUntil else it.until) {
                it.status = QijianInviteStatus.EXPIRED
            }
        }
        if (ready) {
            friends.nextProbes(time, maxInFlight = 4).forEach { probe ->
                request(probe.peer, packet("presence")) { friends.finish(probe, it?.optString("status") == "ok") }
            }
            val pair = pairing
            if (pair != null && !pair.host && pair.confirmed && !pairCalling && time - lastPairPoll >= 2_000) pollPair(pair)
            val activeOffer = offer
            if (activeOffer != null && activeOffer.status == QijianInviteStatus.OPENING && !opening && time - lastOpening >= 2_000) open(activeOffer)
            val active = game
            if (active != null && active.position.winner == null && !active.checking && time - active.lastCheck >= 3_000) pollGame(active)
            val live = footballGame
            if (live != null && !live.session.over && !live.checking && time - live.lastCheck >= 1_500) pollFootball(live)
        }
        publish()
    }

    private fun requireReady(): Boolean {
        if (ready) return true
        message = if (relayAddress == null) "请先配置联机中继。" else "棋室正在连接中继，请稍后再试。"
        return false
    }

    private fun generatePair() {
        if (!requireReady()) return
        if (pairing != null) { page = QijianPage.PAIR_CONFIRM; return }
        if (pairCalling) return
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
        if (code.peer == self) { message = "请使用好友的配对码，不能与本机配对。"; return }
        if (pairing != null || pairCalling) { message = "已有配对请求正在处理。"; return }
        pairCalling = true
        request(code.peer, packet("pair_join", code.token)) { reply ->
            pairCalling = false
            when (reply?.optString("status")) {
                "ok" -> {
                    pairCode = null
                    pairing = Pairing(code, code.peer, false, now() + CODE_TTL)
                    if (page == QijianPage.PAIR || page == QijianPage.FRIENDS) page = QijianPage.PAIR_CONFIRM
                }
                "invalid" -> message = "配对码已失效，请让好友重新显示二维码或分享配对码。"
                "busy" -> message = "好友正在处理另一条配对请求，请稍后再试。"
                else -> message = "连不上好友设备。请让好友打开棋间，并确认双方使用同一个中继。"
            }
        }
    }

    private fun confirmPair() {
        val current = pairing?.takeIf { now() < it.until } ?: return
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
        if (friends.add(pair.peer)) saveFriends()
        pairing = null
        pairCode = null
        if (pair.host) pairReceipts[pair.code.token] = pair
        if (page == QijianPage.PAIR || page == QijianPage.PAIR_CONFIRM) page = QijianPage.FRIENDS
        message = "配对成功：${friendLabel(pair.peer)}。"
    }

    private fun cancelPair() {
        val current = pairing
        if (current != null) request(current.peer, packet("pair_cancel", current.code.token))
        pairing = null
        pairCode = null
        page = QijianPage.FRIENDS
    }

    private fun unpair(peer: String) {
        if (!friends.remove(peer)) return
        offer?.takeIf { it.type == QijianInviteType.DIRECT && it.peer == peer }?.let {
            if (it.outbound) cancelOffer() else declineOffer()
        }
        if (pairing?.peer == peer) cancelPair()
        pairReceipts.values.removeAll { it.peer == peer }
        if (selectedFriendId == peer) selectedFriendId = null
        saveFriends()
        page = QijianPage.FRIENDS
        message = "已在本机解除与 ${friendLabel(peer)} 的配对。"
    }

    private fun liveOnline() = game?.let { it.position.winner == null } == true ||
        footballGame?.session?.over == false

    private fun hasLiveMatch() = liveOnline() ||
        aiGame?.position?.let { it.winner == null } == true ||
        footballAi?.session?.over == false

    /** Nothing here would be missed after a restart: no match, invitation, pairing or half-filled page. */
    val idle get() = page == QijianPage.GAMES && !hasLiveMatch() && !opening && offer?.status !in PENDING &&
        pairing == null && pairCode == null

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

    private fun inviteFriend(game: BoardGame, peer: String) {
        if (peer !in friends) { message = "这台设备尚未配对。"; return }
        if (!checkFree()) return
        val current = Offer(token(), QijianInviteType.DIRECT, true, now() + INVITE_TTL, game, QijianInviteStatus.SENDING, peer)
        offer = current
        page = QijianPage.INVITE
        // Older builds only understand Gomoku; don't let them display new games as Gomoku.
        val kind = if (game == BoardGame.GOMOKU) "invite" else "game_invite"
        request(peer, gamePacket(kind, current.id, game)) { reply ->
            if (offer !== current || current.status != QijianInviteStatus.SENDING) return@request
            current.status = QijianInviteStatus.answered(reply?.optString("status"), friends.reachable(peer))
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
        request(peer, BoardSnapshot.askSide(gamePacket(kind, current.id, current.game))) { reply ->
            opening = false
            if (offer !== current || current.status != QijianInviteStatus.OPENING || reply == null) return@request
            if (current.game == BoardGame.FOOTBALL) {
                val session = readFootballStart(reply, current.id) ?: run {
                    current.status = if (reply.optString("status") == "busy") QijianInviteStatus.BUSY else QijianInviteStatus.FAILED
                    return@request
                }
                current.status = QijianInviteStatus.STARTED
                replaceFootball(FootballGame(current.id, peer, false, current.type, session))
                page = QijianPage.MATCH
                return@request
            }
            val position = readPosition(reply, current.id, current.game)
            val stone = BoardSnapshot.readGuest(reply)
            if (position != null && stone != null) {
                current.status = QijianInviteStatus.STARTED
                val match = Game(current.id, peer, false, current.type, stone, BoardPosition.initial(current.game))
                if (!match.table.adopt(reply, position)) {
                    current.status = QijianInviteStatus.FAILED
                    return@request
                }
                replaceGame(match)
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
        if (footballAi != null || footballGame != null) {
            if (resign) resignFootball()
            return
        }
        aiGame?.let { submitAiMove(it, resign); return }
        val current = game ?: return
        if (!current.connected || current.pending || current.position.winner != null) return
        val stone = current.myStone
        val old = current.position
        if (current.host) {
            val applied = if (resign) current.table.resign(stone) else current.table.play(stone, current.candidate ?: return)
            if (!applied) return
            current.candidate = null
            push(current)
            return
        }
        val kind = when {
            resign -> "resign"
            old.game.pairedRounds -> {
                if (!current.table.play(stone, current.candidate ?: return)) return
                current.candidate = null
                "sync"
            }
            current.table.canPlay(stone, current.candidate ?: return) -> "move"
            else -> return
        }
        val frame = gamePacket(kind, current.id, old.game)
        if (kind == "move") frame.put("cell", current.candidate)
        current.pending = true
        request(current.peer, current.table.guestFrame(frame)) { reply ->
            if (game !== current) return@request
            current.pending = false
            current.candidate = null
            acceptSnapshot(current, reply)
        }
    }

    private fun push(current: Game, polling: Boolean = false) {
        request(current.peer, snapshot(current, "snapshot")) { reply ->
            if (game !== current) return@request
            if (polling) current.checking = false
            if (reply?.optString("status") != "ok") {
                missing(current, reply)
                return@request
            }
            seen(current)
            if (current.table.exchangesState && !reply.has("kind")) {
                val before = current.position
                current.table.receiveGuest(reply)
                // Push a settled round or shot immediately rather than waiting for another poll.
                if (before !== current.position) push(current)
            }
        }
    }

    private fun pollGame(current: Game) {
        current.lastCheck = now()
        if (!ready || current.checking) return
        current.checking = true
        if (current.host && current.table.exchangesState) {
            push(current, polling = true)
            return
        }
        val frame = gamePacket(if (current.host) "game_ping" else "sync", current.id, current.position.game)
        if (!current.host) current.table.guestFrame(frame)
        request(current.peer, frame) { reply ->
            if (game !== current) return@request
            current.checking = false
            if (current.host) {
                if (reply?.optString("status") == "ok") seen(current) else missing(current, reply)
            } else acceptSnapshot(current, reply)
        }
    }

    private fun seen(current: Game) {
        current.lastSeen = now()
        current.connected = true
    }

    private fun missing(current: Game, reply: JSONObject?) {
        if (game !== current) return
        if ((current.position.game.hidden || current.position.game.pairedRounds) && current.position.winner == null && reply?.optString("status") == "gone") {
            game = null
            if (page == QijianPage.MATCH) page = QijianPage.GAMES
            message = "对方已丢失本局状态，无法恢复，请重新开局。"
            return
        }
        current.connected = false
        current.candidate = null
    }

    private fun resignFootball() {
        val local = footballAi
        if (local != null) {
            footballAiJob?.cancel()
            local.session.resign()
            return
        }
        val current = footballGame ?: return
        if (!current.connected || current.pending || current.session.phase != FootballPhase.CHOOSE) return
        if (!current.session.resign()) return
        sendFootball(current)
    }

    private fun sendFootball(current: FootballGame) {
        if (!ready) { missingFootball(current); return }
        val kind = if (current.host) "fball_ping" else "fball_sync"
        current.pending = true
        request(current.peer, footballState(current, kind)) { reply ->
            if (footballGame !== current) return@request
            current.pending = false
            if (reply == null || !applyFootball(current, reply)) { missingFootball(current); return@request }
            seenFootball(current)
            val reveal = current.session.outgoingReveal()
            if (reveal != null && reveal.first != current.sentReveal) {
                current.sentReveal = reveal.first
                sendFootball(current)
            }
        }
    }

    private fun pollFootball(current: FootballGame) {
        current.lastCheck = now()
        if (!ready || current.checking) return
        current.checking = true
        val kind = if (current.host) "fball_ping" else "fball_sync"
        request(current.peer, footballState(current, kind)) { reply ->
            if (footballGame !== current) return@request
            current.checking = false
            if (reply == null || !applyFootball(current, reply)) missingFootball(current) else seenFootball(current)
        }
    }

    private fun seenFootball(current: FootballGame) {
        current.lastSeen = now()
        current.connected = true
    }

    private fun missingFootball(current: FootballGame) {
        if (footballGame !== current) return
        current.connected = false
    }

    /** Applies a peer state body: settled rounds first, then this round's digest and reveal. */
    private fun applyFootball(current: FootballGame, body: JSONObject): Boolean {
        val session = current.session
        if (body.optString("id") != current.id || readGame(body) != BoardGame.FOOTBALL) return false
        val first = (body.opt("first") as? Int)?.takeIf { it in 1..2 } ?: return false
        val array = body.optJSONArray("rounds") ?: return false
        if (array.length() > FootballRules.MAX_ROUNDS * 2) return false
        val rounds = ArrayList<Int>(array.length())
        for (index in 0 until array.length()) rounds += (array.opt(index) as? Int) ?: return false
        val resigned = (body.opt("resigned") as? Int)?.takeIf { it in 0..2 } ?: return false
        if (!session.adopt(first, rounds, resigned.takeIf { it != 0 })) return true
        val round = (body.opt("rnd") as? Int) ?: return false
        if (round == session.position.round && !session.over) {
            val digest = body.optString("lockDigest")
            if (digest.isNotEmpty()) session.peerLock(round, digest)
            // A reveal that arrives before this device locked is dropped; the peer resends it.
            if (session.locked) {
                val salt = body.optString("revealSalt")
                val code = body.opt("revealCode") as? Int
                if (salt.isNotEmpty() && code != null) session.peerReveal(round, code, salt)
            }
        }
        advance(session)
        return true
    }

    private fun acceptSnapshot(current: Game, body: JSONObject?): Boolean {
        val previous = current.position
        val next = body?.let { BoardSnapshot.read(it, current.id, previous.game, previous) }
        if (next == null) {
            missing(current, body)
            return false
        }
        if (next.revision < previous.revision) return true
        if (!current.table.adopt(body, next)) return false
        if (next.revision > previous.revision || !current.connected) current.candidate = null
        seen(current)
        return true
    }

    private fun incoming(peer: String, body: JSONObject): JSONObject {
        val kind = body.optString("kind")
        val id = body.optString("id")
        if (kind == "presence") return answer(if (peer in friends) "ok" else "invalid")
        if (!QijianCode.TOKEN.matches(id)) return answer("invalid")
        when (kind) {
            "pair_join" -> {
                val code = pairCode?.takeIf { it.token == id && now() < pairCodeUntil } ?: return answer("invalid")
                val current = pairing
                if (current != null) return answer(if (current.host && current.peer == peer && current.code.token == id) "ok" else "busy")
                if (pairCalling) return answer("busy")
                pairing = Pairing(code, peer, true, pairCodeUntil)
                if (page == QijianPage.PAIR || page == QijianPage.FRIENDS) page = QijianPage.PAIR_CONFIRM
                return answer("ok")
            }
            "pair_vote" -> {
                val receipt = pairReceipts[id]
                if (receipt?.peer == peer && now() < receipt.until && peer in friends) return answer("ok")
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
                if (peer !in friends) return answer("invalid")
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
                if (boardGame == BoardGame.FOOTBALL) return openFootball(id, peer, type)
                val active = game
                if (active != null && active.host && active.id == id && active.peer == peer && active.type == type) {
                    if (boardGame != active.position.game) return answer("invalid")
                    seen(active); return snapshot(active)
                }
                if (hasLiveMatch()) return answer("busy")
                val current = offer?.takeIf { it.outbound && it.id == id && it.type == type && it.game == boardGame && now() < it.until &&
                    (it.status == QijianInviteStatus.WAITING || it.status == QijianInviteStatus.SENDING) } ?: return answer("invalid")
                if (type == QijianInviteType.DIRECT && (current.peer != peer || peer !in friends)) return answer("invalid")
                current.peer = peer
                current.status = QijianInviteStatus.STARTED
                val match = Game(id, peer, true, type, 3 - BoardSnapshot.dealGuest(body), BoardPosition.initial(boardGame))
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
            // Never touches the board or the connection state: a lost or repeated line changes no game.
            "say" -> {
                if (online()?.let { it.id == id && it.peer == peer } != true) return answer("gone")
                talk.hear(TalkLine.fromWire(body.optString("line")) ?: return answer("invalid"))
                return answer("ok")
            }
        }
        val boardGame = readGame(body) ?: return answer("invalid")
        if (kind == "fball_ping" || kind == "fball_sync") {
            if (boardGame != BoardGame.FOOTBALL) return answer("invalid")
            val active = footballGame?.takeIf { it.id == id && it.peer == peer }
            val target = active ?: previousFootball?.takeIf { it.id == id && it.peer == peer } ?: return answer("invalid")
            if (active != null) {
                // The guest syncs up to the host and the host pings the guest; both bodies are states.
                if ((kind == "fball_sync") != active.host) return answer("invalid")
                applyFootball(active, body)
            }
            seenFootball(target)
            return footballState(target, "fball_state")
        }
        val active = game?.takeIf { it.id == id && it.peer == peer && it.position.game == boardGame } ?: run {
            val finished = previousFinish?.takeIf { it.id == id && it.peer == peer && it.position.game == boardGame }
            if (finished != null && kind in setOf("sync", "move", "resign")) return snapshot(finished)
            val starting = offer?.let { it.id == id && it.peer == peer && it.status == QijianInviteStatus.OPENING } == true
            return answer(if ((boardGame.hidden || boardGame.pairedRounds) && !starting) "gone" else "invalid")
        }
        return when (kind) {
            "snapshot" -> {
                if (active.host) return answer("invalid")
                if (!acceptSnapshot(active, body)) return answer("invalid")
                if (active.table.exchangesState) active.table.guestFrame(answer("ok")) else answer("ok")
            }
            // A ping is not a confirmed snapshot: the guest stays locked until sync returns.
            "game_ping" -> if (!active.host) answer("ok") else answer("invalid")
            "sync", "move", "resign" -> {
                if (!active.host) return answer("invalid")
                seen(active)
                val before = active.position
                active.table.receiveGuest(body)
                if (before !== active.position) active.candidate = null
                snapshot(active)
            }
            else -> answer("invalid")
        }
    }

    private fun openFootball(id: String, peer: String, type: QijianInviteType): JSONObject {
        val active = footballGame
        if (active != null && active.host && active.id == id && active.peer == peer && active.type == type) {
            seenFootball(active)
            return footballState(active, "fball_state")
        }
        if (hasLiveMatch()) return answer("busy")
        val current = offer?.takeIf {
            it.outbound && it.id == id && it.type == type && it.game == BoardGame.FOOTBALL && now() < it.until &&
                (it.status == QijianInviteStatus.WAITING || it.status == QijianInviteStatus.SENDING)
        } ?: return answer("invalid")
        if (type == QijianInviteType.DIRECT && (current.peer != peer || peer !in friends)) return answer("invalid")
        current.peer = peer
        current.status = QijianInviteStatus.STARTED
        val match = FootballGame(id, peer, true, type, FootballSession(id, 1, footballFirst))
        footballFirst = 3 - footballFirst
        replaceFootball(match)
        page = QijianPage.MATCH
        return footballState(match, "fball_state")
    }

    private fun publish() {
        val player = self
        mutableState.value = QijianState(page, ready, player, friends.list, selectedFriendId,
            pairCode?.toString(), pairing?.peer, pairing?.confirmed == true,
            offer?.let {
                val code = if (player != null && it.type == QijianInviteType.ROOM && it.outbound && it.status == QijianInviteStatus.WAITING) {
                    QijianCode(player, it.id, it.game).toString()
                } else null
                QijianInvitation(it.game, it.type, it.status, code, it.peer, it.until)
            },
            aiGame?.let { it.table.toMatch(HUMAN_STONE, QijianConnection.LOCAL, it.candidate, difficulty = it.difficulty) }
                ?: footballAi?.let { it.session.toMatch(QijianConnection.LOCAL, difficulty = it.difficulty) }
                ?: game?.let {
                    val connection = when {
                        it.position.winner != null || (ready && it.connected) -> QijianConnection.ONLINE
                        now() - it.lastSeen >= 20_000 -> QijianConnection.LOST
                        else -> QijianConnection.RECONNECTING
                    }
                    it.table.toMatch(it.myStone, connection, it.candidate, it.pending || it.table.target != null)
                }
                ?: footballGame?.let {
                    val connection = when {
                        it.session.over || (ready && it.connected) -> QijianConnection.ONLINE
                        now() - it.lastSeen >= 20_000 -> QijianConnection.LOST
                        else -> QijianConnection.RECONNECTING
                    }
                    it.session.toMatch(connection, it.pending)
                },
            message, pairCalling, selectedGame, selectedDifficulty,
            relayAddress = relayAddress, canChangeRelay = canChangeRelay(), relayError = relayError,
            talk = talk.state(canTalk(), largeTalk),
        )
    }

    private fun BoardTable.toMatch(
        myStone: Int,
        connection: QijianConnection,
        candidate: Int?,
        pending: Boolean = false,
        difficulty: AiDifficulty? = null,
    ): QijianMatch = with(position) {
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
            rules is QuoridorPosition -> when (rules.end) {
                QuoridorEnd.GOAL -> "先抵达对面底线。"
                QuoridorEnd.REPETITION -> "同一局面第三次出现，判和。"
                QuoridorEnd.MOVE_LIMIT -> "达到 256 手上限，判和。"
                null -> null
            }
            rules is PlanesPosition -> "击毁三架飞机，红方 ${rules.score(1)} 架，蓝方 ${rules.score(2)} 架。"
            rules is MinesPosition -> "先找到六颗雷，红方 ${rules.score(1)} 分，蓝方 ${rules.score(2)} 分。"
            rules is RoundPosition -> rules.reason
            rules is PasturePosition -> rules.reason
            rules is BanqiPosition -> rules.reason
            rules is JunglePosition -> rules.reason
            rules is BoxesPosition -> "方格已围完，红方 ${rules.cells.count { it == 1 }} 格，蓝方 ${rules.cells.count { it == 2 }} 格。"
            rules is KalahPosition -> if (rules.endedByMoveLimit) "达到 ${game.maxMoves} 手上限，判和。"
                else "清盘后，红仓 ${board[KalahRules.store(1)]} 粒，蓝仓 ${board[KalahRules.store(2)]} 粒。"
            winner == 0 -> "棋盘已下满，双方均未连成五子。"
            else -> "${if (winner == 1) "黑" else "白"}棋连成五子或以上。"
        }
        val choices = if (rules is RoundPosition && winner == null) rules.choices(myStone) else legalMoves
        QijianMatch(game, board, choices, passed, myStone, turn, moves.lastOrNull(),
            winning, result, connection, candidate, pending, moves.size, reason, difficulty, inCheck,
            rules = rules, quoridorLastFrom = quoridorLastFrom,
            lockedAction = locks?.mine, peerLocked = locks?.peerLocked == true,
            airfield = hangar?.let { AirfieldView(it.fleet, it.locked, this@toMatch.ready) })
    }

    private fun FootballSession.toMatch(
        connection: QijianConnection,
        pending: Boolean = false,
        difficulty: AiDifficulty? = null,
    ): QijianMatch {
        val current = position
        val result = when (current.winner) {
            null -> null
            0 -> QijianResult.DRAW
            seat -> QijianResult.WIN
            else -> QijianResult.LOSS
        }
        val reason = when {
            current.winner == null -> null
            current.resigned == seat -> "你已认输。"
            current.resigned != null -> "对手已认输。"
            else -> "${FootballRules.reason(current)}。"
        }
        return QijianMatch(BoardGame.FOOTBALL, emptyList(), emptySet(), null, seat, current.holder, null,
            emptyList(), result, connection, null, pending, current.rounds.size / 2, reason, difficulty,
            football = FootballView(seat, current, FootballRules.legal(current, seat), phase, draftKind, draft,
                why, fault, lastRound, peerLocked))
    }

    private companion object {
        const val HUMAN_STONE = 1
        const val AI_STONE = 2
        const val CODE_TTL = 5 * 60_000L
        const val INVITE_TTL = 30_000L
        const val OPEN_TTL = 60_000L
        const val UNSENT = "没发出去"
        const val RELAY_TIMEOUT = "中继连接超时，正在自动重试。请检查网络和 HTTPS 地址。"
        const val RELAY_START_FAILED = "无法启动中继连接，正在自动重试。请检查 HTTPS 地址。"
        const val RELAY_LIBRARY_FAILED = "无法加载联机库，正在自动重试。请检查 APK 架构。"
        val PENDING = setOf(QijianInviteStatus.SENDING, QijianInviteStatus.WAITING, QijianInviteStatus.INCOMING, QijianInviteStatus.OPENING)
        fun now() = System.currentTimeMillis()
        fun token() = UUID.randomUUID().toString().replace("-", "")
        fun packet(kind: String, id: String = "") = JSONObject().put("kind", kind).put("id", id)
        fun gamePacket(kind: String, id: String, game: BoardGame) = packet(kind, id).put("game", game.wireId)
        fun answer(status: String) = JSONObject().put("status", status)
        fun parse(text: String) = runCatching { JSONObject(text) }.getOrNull()

        fun readGame(body: JSONObject) = BoardSnapshot.readGame(body)

        fun snapshot(game: Game, kind: String = "position") =
            game.table.snapshot(gamePacket(kind, game.id, game.position.game))

        fun readPosition(body: JSONObject, id: String, game: BoardGame) = BoardSnapshot.read(body, id, game)

        /**
         * One body carries everything a peer may know: the settled rounds, this round's digest and,
         * once the peer's digest is known, this round's plaintext command and salt.
         */
        fun footballState(game: FootballGame, kind: String): JSONObject {
            val session = game.session
            val current = session.position
            val lock = session.outgoingLock()
            val reveal = session.outgoingReveal()
            return gamePacket(kind, game.id, BoardGame.FOOTBALL)
                .put("first", current.first)
                .put("rounds", JSONArray(current.rounds))
                .put("resigned", current.resigned ?: 0)
                .put("rnd", current.round)
                .put("lockRound", lock?.first ?: 0)
                .put("lockDigest", lock?.second ?: "")
                .put("revealRound", reveal?.first ?: 0)
                .put("revealCode", reveal?.second ?: 0)
                .put("revealSalt", reveal?.third ?: "")
        }

        /** A fresh match must start empty, so a guest never adopts a snapshot it cannot verify. */
        fun readFootballStart(body: JSONObject, id: String): FootballSession? {
            if (body.optString("kind") != "fball_state" || body.optString("id") != id || readGame(body) != BoardGame.FOOTBALL) return null
            val first = (body.opt("first") as? Int)?.takeIf { it in 1..2 } ?: return null
            if (body.optJSONArray("rounds")?.length() != 0 || body.opt("resigned") != 0) return null
            return FootballSession(id, 2, first)
        }
    }
}
