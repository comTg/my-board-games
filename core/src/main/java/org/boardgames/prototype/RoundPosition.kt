package org.boardgames.prototype

/** A confirmed action is always a complete (red, blue) pair, never a player's draft.
 * Seat zero denotes simultaneous settlement, not either player's turn. */
internal sealed interface RoundPosition : TurnPosition {
    val round: Int // Number of completed rounds.
    val reason: String?
    override val turn get() = 0
    fun choices(seat: Int): Set<Int>
    fun resolve(red: Int, blue: Int): RoundPosition

    override val legalMoves: Set<Int> get() = buildSet {
        for (red in choices(1)) for (blue in choices(2)) add(pair(red, blue))
    }

    override fun play(move: Int): RoundPosition? {
        if (move < BASE) return null
        val red = action(move, 1)
        val blue = action(move, 2)
        if (red !in choices(1) || blue !in choices(2)) return null
        return resolve(red, blue)
    }

    companion object {
        private const val BASE = 10_000
        fun pair(red: Int, blue: Int) = BASE + red * 100 + blue
        fun action(pair: Int, seat: Int) = if (seat == 1) (pair - BASE) / 100 else (pair - BASE) % 100
        fun ordered(seat: Int, mine: Int, theirs: Int) = if (seat == 1) pair(mine, theirs) else pair(theirs, mine)
    }
}

internal fun higherScore(red: Int, blue: Int) = when {
    red > blue -> 1
    red < blue -> 2
    else -> 0
}
