package org.boardgames.prototype

import org.json.JSONObject

/** Per-match private choices, deliberately outside the public position used by AI and replay.
 * The host commits before seeing a guest command. The guest only accepts the resulting pair
 * with proof of that same commitment, even if the first response was lost. */
internal class RoundLocks(game: BoardGame, matchId: String, private val seat: Int) {
    private val domain = "${game.wireId}:$matchId"
    private var salt: String? = null
    private var digest: String? = null
    private var peerDigest: String? = null
    private var lastProof: String? = null
    private var resignationSent = false
    var mine: Int? = null
        private set
    val peerLocked get() = peerDigest != null

    fun lock(round: Int, action: Int) {
        check(mine == null)
        val nonce = FootballDigest.salt()
        mine = action
        salt = nonce
        digest = FootballDigest.of(domain, round, seat, action, nonce)
    }

    fun writeHost(body: JSONObject) {
        digest?.let { body.put("lock", it) }
        lastProof?.let { body.put("proof", it) }
    }

    fun writeGuest(body: JSONObject) {
        if (body.opt("kind") == "resign") {
            resignationSent = true
            return
        }
        digest?.let { body.put("lock", it) }
        if (peerLocked && mine != null) body.put("choice", mine).put("salt", salt)
    }

    /** Called by the host after checking the revision. A stale or altered reveal cannot unlock anything. */
    fun receive(body: JSONObject, current: BoardPosition): BoardPosition? {
        val lock = body.opt("lock") as? String ?: return null
        if (!FootballDigest.PATTERN.matches(lock) || peerLocked && peerDigest != lock) return null
        peerDigest = lock
        val local = mine ?: return null
        val choice = body.opt("choice") as? Int ?: return null
        val nonce = body.opt("salt") as? String ?: return null
        if (!valid(current, choice, nonce, lock)) return null
        val next = settle(current, local, choice) ?: return null
        lastProof = salt
        clear()
        return next
    }

    fun settleSolo(current: BoardPosition, ai: Int): BoardPosition? {
        val next = settle(current, mine ?: return null, ai) ?: return null
        clear()
        return next
    }

    private fun settle(current: BoardPosition, local: Int, other: Int): BoardPosition? {
        if (other !in (current.rules as RoundPosition).choices(3 - seat)) return null
        return current.play(current.turn, RoundPosition.ordered(seat, local, other))
    }

    private fun valid(current: BoardPosition, choice: Int, nonce: String, lock: String) =
        FootballDigest.PATTERN.matches(nonce) &&
            FootballDigest.matches(domain, current.moves.size, 3 - seat, choice, nonce, lock)

    /** A guest cannot have missed two rounds: the next one requires another local lock. */
    fun adopt(body: JSONObject, current: BoardPosition, next: BoardPosition): Boolean {
        val lock = body.opt("lock") as? String
        if (body.has("lock") && (lock == null || !FootballDigest.PATTERN.matches(lock))) return false
        if (next.resigned == seat && current.resigned == null &&
            (!resignationSent || next.moves.size != current.moves.size)) return false
        if (next.moves.size != current.moves.size) {
            if (next.moves.size != current.moves.size + 1) return false
            val pair = next.moves.last()
            if (RoundPosition.action(pair, seat) != mine) return false
            val proof = body.opt("proof") as? String ?: return false
            if (!valid(current, RoundPosition.action(pair, 3 - seat), proof, peerDigest ?: return false)) return false
            clear()
        } else if (peerLocked && lock != null && lock != peerDigest) return false
        if (next.winner != null) clear() else if (lock != null) peerDigest = lock
        return true
    }

    fun clear() {
        mine = null
        resignationSent = false
        digest = null
        salt = null
        peerDigest = null
    }
}
