package org.boardgames.prototype

internal enum class FootballPhase { CHOOSE, LOCKED, REVEAL, OVER }

/** The last settled round, kept for the reveal animation and the text recap. */
internal data class FootballRound(
    val before: FootballPosition,
    val mine: FootballCommand,
    val theirs: FootballCommand,
    val outcome: FootballOutcome,
)

/**
 * One match's simultaneous rounds, independent of transport and JSON so it can be unit tested.
 * A round settles only when both commands are known and the peer's command matches the digest it
 * locked earlier; every message is keyed by round number, so repeats and stale frames are no-ops.
 */
internal class FootballSession(
    val matchId: String,
    val seat: Int,
    first: Int,
) {
    var position: FootballPosition = FootballRules.initial(first); private set
    var phase: FootballPhase = FootballPhase.CHOOSE; private set
    var draftKind: FootballKind? = null; private set
    var draft: FootballCommand? = null; private set
    var why: String? = null; private set
    var fault: String? = null; private set
    var lastRound: FootballRound? = null; private set

    private var myCommand: FootballCommand? = null
    private var mySalt: String? = null
    private var myDigest: String? = null
    private var peerDigest: String? = null
    private var peerCommand: FootballCommand? = null
    private var peerSalt: String? = null

    val peerSeat get() = FootballRules.other(seat)
    val over get() = position.winner != null
    val locked get() = myCommand != null
    val peerLocked get() = peerDigest != null
    val legal get() = FootballRules.legal(position, seat)

    /** Picks a command kind; an unavailable kind only reports why it cannot be used. */
    fun pick(kind: FootballKind): Boolean {
        if (phase != FootballPhase.CHOOSE || fault != null) return false
        val options = legal
        why = when (kind) {
            FootballKind.SHOOT -> options.whyShoot
            FootballKind.TACKLE -> options.whyTackle
            else -> null
        }
        val available = when (kind) {
            FootballKind.MOVE -> options.move.isNotEmpty()
            FootballKind.GUARD -> options.guard
            FootballKind.SHOOT -> options.shoot != null
            FootballKind.TACKLE -> options.tackle != null
            FootballKind.BLOCK -> options.block.isNotEmpty()
        }
        if (!available) return false
        draftKind = kind
        draft = if (kind == FootballKind.GUARD) FootballCommand(kind) else null
        return true
    }

    /** Selects the target of the picked kind: a pitch cell, or a goal row for a shot. */
    fun target(value: Int): Boolean {
        if (phase != FootballPhase.CHOOSE || fault != null) return false
        val kind = draftKind ?: return false
        val command = FootballCommand(kind, value)
        if (!FootballRules.isLegal(position, seat, command)) return false
        draft = command
        why = null
        return true
    }

    fun lock(): Boolean {
        if (phase != FootballPhase.CHOOSE || fault != null) return false
        val command = draft ?: return false
        if (!FootballRules.isLegal(position, seat, command)) return false
        val salt = FootballDigest.salt()
        myCommand = command
        mySalt = salt
        myDigest = FootballDigest.of(matchId, position.round, seat, command.code(), salt)
        draft = null
        draftKind = null
        why = null
        phase = FootballPhase.LOCKED
        settle(verify = true)
        return fault == null
    }

    /** The digest to send for this round; resent unchanged until the round settles. */
    fun outgoingLock(): Pair<Int, String>? = myDigest?.let { position.round to it }

    /** The plaintext command and salt, only once the peer's lock for this round is known. */
    fun outgoingReveal(): Triple<Int, Int, String>? {
        val command = myCommand ?: return null
        val salt = mySalt ?: return null
        if (peerDigest == null) return null
        return Triple(position.round, command.code(), salt)
    }

    fun peerLock(round: Int, digest: String): Boolean {
        if (fault != null || over || round != position.round) return false
        if (!FootballDigest.PATTERN.matches(digest)) return fail("对手发来的锁定摘要无效，本局已停止。")
        if (peerDigest != null && peerDigest != digest) return fail("对手在同一回合改动了锁定摘要，本局已停止。")
        peerDigest = digest
        settle(verify = true)
        return fault == null
    }

    fun peerReveal(round: Int, code: Int, salt: String): Boolean {
        if (fault != null || over || round != position.round) return false
        if (myDigest == null) return fail("对手在你锁定之前就发送了指令，本局已停止。")
        val command = FootballCommand.fromCode(code) ?: return fail("对手发来的指令无法识别，本局已停止。")
        if (!FootballRules.isLegal(position, peerSeat, command)) return fail("对手发来了非法指令，本局已停止。")
        if (peerCommand != null && peerCommand != command) return fail("对手在同一回合发送了两条不同的指令，本局已停止。")
        peerCommand = command
        peerSalt = salt
        settle(verify = true)
        return fault == null
    }

    /** Offline play: the AI answers without locking, so its command settles without a digest. */
    fun settleLocally(theirs: FootballCommand): Boolean {
        if (fault != null || over || myCommand == null) return false
        if (!FootballRules.isLegal(position, peerSeat, theirs)) return false
        peerCommand = theirs
        settle(verify = false)
        return fault == null
    }

    /** Leaves the reveal and returns to choosing; the last round stays available for the recap. */
    fun next(): Boolean {
        if (phase != FootballPhase.REVEAL) return false
        phase = FootballPhase.CHOOSE
        return true
    }

    fun resign(): Boolean {
        if (fault != null || over) return false
        position = FootballRules.resign(position, seat) ?: return false
        clearRound()
        draft = null
        draftKind = null
        why = null
        lastRound = null
        phase = FootballPhase.OVER
        return true
    }

    /**
     * Applies a confirmed snapshot. A snapshot behind this device is ignored, an equal one must
     * match exactly, and a newer one replaces the state without replaying settled rounds.
     */
    fun adopt(first: Int, rounds: List<Int>, resigned: Int?): Boolean {
        if (fault != null) return false
        // Only a local confirmation can resign this seat. An old or divergent snapshot
        // must not replace a previously settled round or undo a finished match.
        if (resigned == seat && position.resigned != seat) return false
        if (first != position.first) return fail("对局的首攻方与本机不一致，本局已停止。")
        val rebuilt = FootballRules.restore(first, rounds, resigned)
            ?: return fail("对手发来的回合记录无法重放，本局已停止。")
        if (rebuilt.revision < position.revision) return true
        if (rebuilt.revision > position.revision && (over || rounds.take(position.rounds.size) != position.rounds)) return false
        if (rebuilt.revision == position.revision) {
            return if (rebuilt == position) true else fail("两端重算的回合结果不一致，本局已停止。")
        }
        val settled = if (resigned == null) replayLast(first, rounds, rebuilt) else null
        clearRound()
        draft = null
        draftKind = null
        why = null
        lastRound = settled
        position = rebuilt
        phase = if (position.winner != null) FootballPhase.OVER else FootballPhase.CHOOSE
        return true
    }

    /** Rebuilds the round a snapshot ends with, so an adopted jump still has a reveal and a recap. */
    private fun replayLast(first: Int, rounds: List<Int>, rebuilt: FootballPosition): FootballRound? {
        if (rounds.size < 2) return null
        val before = if (rounds.size == 2) FootballRules.initial(first)
        else FootballRules.restore(first, rounds.dropLast(2), null) ?: return null
        val c1 = FootballCommand.fromCode(rounds[rounds.size - 2]) ?: return null
        val c2 = FootballCommand.fromCode(rounds[rounds.size - 1]) ?: return null
        val outcome = FootballRules.resolve(before, c1, c2) ?: return null
        if (outcome.next != rebuilt) return null
        return FootballRound(before, if (seat == 1) c1 else c2, if (seat == 1) c2 else c1, outcome)
    }

    private fun settle(verify: Boolean) {
        val mine = myCommand ?: return
        val theirs = peerCommand ?: return
        if (verify) {
            val digest = peerDigest ?: return
            val salt = peerSalt ?: return
            if (!FootballDigest.matches(matchId, position.round, peerSeat, theirs.code(), salt, digest)) {
                fail("对手的指令摘要不符，本局已停止。")
                return
            }
        }
        val before = position
        val ordered = if (seat == 1) mine to theirs else theirs to mine
        val outcome = FootballRules.resolve(before, ordered.first, ordered.second)
        if (outcome == null) {
            fail("这一回合的指令无法结算，本局已停止。")
            return
        }
        position = outcome.next
        lastRound = FootballRound(before, mine, theirs, outcome)
        clearRound()
        phase = if (position.winner != null) FootballPhase.OVER else FootballPhase.REVEAL
    }

    private fun clearRound() {
        myCommand = null
        mySalt = null
        myDigest = null
        peerDigest = null
        peerCommand = null
        peerSalt = null
    }

    private fun fail(message: String): Boolean {
        fault = message
        return false
    }
}
