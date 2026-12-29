package org.boardgames.prototype

import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import org.json.JSONObject

/** Requests name a cell (0..99); confirmed history also names its public answer.
 * Banqi's already face-up moves use a separate range. A request can never supply its own answer. */
internal object Reveal {
    fun event(cell: Int, value: Int) = (1 + value) * 100 + cell
    fun cell(event: Int) = event % 100
    fun value(event: Int) = event / 100 - 1
}

/** Private, per-match adjudicator. Never part of a BoardPosition, AI input, snapshot or log.
 * Only the host deals a shared board. In Planes each endpoint owns just the fleet it defends. */
internal class BoardTable(
    initial: BoardPosition,
    private val seat: Int,
    private val host: Boolean,
    private val solo: Boolean = false,
    random: Random = SecureRandom().asKotlinRandom(),
    matchId: String? = null,
) {
    init {
        require(seat in 1..2 && (!solo || host))
        // A public snapshot cannot recreate the secrets of a suspended game.
        require(!(initial.game.hidden || initial.game.pairedRounds) || initial.revision == 0)
    }
    var position = initial
        private set
    private val deal = if (!host) null else when (initial.game) {
        BoardGame.BANQI -> BanqiRules.bag.shuffled(random)
        BoardGame.MINES -> MinesRules.deal(random)
        else -> null
    }
    val locks = if (initial.game.pairedRounds) RoundLocks(initial.game, if (solo) "solo" else requireNotNull(matchId), seat) else null
    val hangar = if (initial.game == BoardGame.PLANES) Hangar() else null
    private val opponent = if (solo && hangar != null) PlanesRules.randomFleet(random) else null
    private var peerReady = solo
    private val submitted = mutableSetOf<Int>()
    // Bound to this revision. A lost request is retried, never carried into a newer turn.
    var resigning = false
        private set
    // Host freezes a target until the defender answers. Guest remembers it so retries can
    // only elicit the same answer, never a second probe at the same revision.
    var target: Int? = null
        private set
    val ready get() = hangar == null || (hangar.locked && peerReady)

    val exchangesState get() = hangar != null || locks != null
    val aiToMove get() = solo && position.winner == null &&
        (if (locks != null) locks.mine != null else position.turn != seat)

    fun canPlay(stone: Int, action: Int): Boolean {
        if (resigning) return false
        if (locks == null) return ready && target == null && stone == position.turn && action in position.legalMoves
        val actor = if (locks.mine == null) seat else if (solo) 3 - seat else return false
        return position.winner == null && stone == actor && action in (position.rules as RoundPosition).choices(stone)
    }

    fun play(stone: Int, action: Int): Boolean {
        if (!canPlay(stone, action)) return false
        if (locks != null) {
            if (stone == seat) locks.lock(position.moves.size, action)
            else position = locks.settleSolo(position, action) ?: return false
            return true
        }
        if (!host) return false
        val event = when (position.game) {
            BoardGame.BANQI -> if (action < 32) Reveal.event(action, BanqiRules.code(checkNotNull(deal)[action])) else action
            BoardGame.MINES -> Reveal.event(action, checkNotNull(deal)[action])
            BoardGame.PLANES -> {
                val fleet = if (stone != seat) checkNotNull(hangar).fleet else opponent
                if (fleet == null) {
                    target = action
                    return true
                }
                Reveal.event(action, PlanesRules.answer(fleet, action))
            }
            else -> action
        }
        position = position.play(stone, event) ?: return false
        return true
    }

    fun resign(stone: Int): Boolean {
        if (!host) return false
        position = position.resign(stone) ?: return false
        target = null
        locks?.clear()
        return true
    }

    fun snapshot(body: JSONObject): JSONObject {
        check(host)
        if (hangar != null) body.put("ready", hangar.locked).put("target", target ?: -1)
        locks?.writeHost(body)
        return BoardSnapshot.write(body, position, 3 - seat)
    }

    /** A guest sends a raw action or sync, never the board. Feedback is repeated until confirmed. */
    fun guestFrame(body: JSONObject): JSONObject {
        check(!host)
        body.put("rev", position.revision)
        if (body.opt("kind") == "resign" && position.winner == null) resigning = true
        if (resigning) {
            // Polls retry the same resignation. Snapshot acknowledgements stay bare: neither
            // a delayed lock nor a pending air strike may elicit a reveal while resigning.
            if (body.has("kind")) body.put("kind", "resign").remove("cell")
            return body
        }
        locks?.writeGuest(body)
        if (position.game.hidden && body.opt("kind") == "move") {
            (body.opt("cell") as? Int)?.takeIf { canPlay(seat, it) }?.let(submitted::add)
        }
        if (hangar != null) {
            body.put("ready", hangar.locked)
            target?.let { body.put("feedback", Reveal.event(it, PlanesRules.answer(hangar.fleet, it))) }
        }
        return body
    }

    /** Called for both requests and acknowledgements. A stale response is a no-op. */
    fun receiveGuest(body: JSONObject) {
        if (!host || body.opt("rev") != position.revision || position.winner != null) return
        if (locks != null) {
            if (body.opt("kind") == "resign") resign(3 - seat)
            else locks.receive(body, position)?.let { position = it }
            return
        }
        if (hangar != null && body.opt("ready") == true) peerReady = true
        when (body.optString("kind")) {
            "resign" -> resign(3 - seat)
            "move" -> (body.opt("cell") as? Int)?.let { play(3 - seat, it) }
            else -> {
                val cell = target ?: return
                val event = body.opt("feedback") as? Int ?: return
                if (Reveal.cell(event) != cell) return
                position = position.play(seat, event) ?: return
                target = null
            }
        }
    }

    fun adopt(body: JSONObject, next: BoardPosition): Boolean {
        if (host || !BoardSnapshot.follows(position, next)) return false
        if (BoardSnapshot.readGuest(body) != seat) return false
        if (next.resigned == seat && position.resigned == null &&
            (!resigning || next.moves.size != position.moves.size)) return false
        if (locks != null && !locks.adopt(body, position, next)) return false
        if (position.game.hidden) {
            // A sync may include multiple host turns (e.g. a run of mines), but can only
            // confirm a guest turn actually requested from this revision.
            var shooter = position.turn
            for (i in position.moves.size until next.moves.size) {
                val event = next.moves[i]
                val action = if (event >= BanqiRules.MOVE_BASE) event else Reveal.cell(event)
                if (shooter == seat && (i != position.moves.size || action !in submitted)) return false
                if (shooter != seat && hangar != null) {
                    // Verify the incoming report against the locked fleet, including the final shot.
                    if (action != target || Reveal.value(event) != PlanesRules.answer(hangar.fleet, action)) return false
                }
                if (position.game != BoardGame.MINES || Reveal.value(event) != MinesRules.MINE) shooter = 3 - shooter
            }
        }
        if (hangar != null) {
            val locked = body.opt("ready") as? Boolean ?: return false
            val shot = body.opt("target") as? Int ?: return false
            if (peerReady && !locked) return false
            if (shot != -1 && (next.turn == seat || shot !in next.legalMoves)) return false
            if ((shot != -1 || next.moves.isNotEmpty()) && (!locked || !hangar.locked)) return false
            if (target != null && next.revision == position.revision && shot != target) return false
            peerReady = locked
            target = shot.takeIf { it != -1 }
        }
        if (next.revision > position.revision) {
            resigning = false
            submitted.clear()
            position = next
        }
        return true
    }
}
