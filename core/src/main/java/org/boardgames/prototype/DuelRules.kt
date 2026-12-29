package org.boardgames.prototype

internal enum class DuelMove(val label: String, val energy: Int) {
    STRIKE("普攻", -1), HEAVY("重击", -2), BLOCK("格挡", 1), DODGE("闪避", -1), CHARGE("蓄力", 2);

    /** Damage dealt, including the counter when dodging a heavy blow. */
    fun damage(other: DuelMove): Int = when (this) {
        STRIKE -> if (other == BLOCK) 0 else 1
        HEAVY -> when (other) { DODGE -> 0; BLOCK -> 1; else -> 2 }
        DODGE -> if (other == HEAVY) 1 else 0
        else -> 0
    }
}

internal data class Fighter(val hp: Int = 5, val energy: Int = 3) {
    fun after(mine: DuelMove, other: DuelMove) = Fighter(
        (hp - other.damage(mine)).coerceAtLeast(0), (energy + mine.energy).coerceAtMost(4))
}

internal data class DuelPosition(
    val red: Fighter = Fighter(),
    val blue: Fighter = Fighter(),
    override val round: Int = 0,
) : RoundPosition {
    override val board get() = listOf(red.hp, red.energy, blue.hp, blue.energy)
    override val winner = if (red.hp == 0 || blue.hp == 0 || round == LIMIT) higherScore(red.hp, blue.hp) else null
    fun fighter(seat: Int) = if (seat == 1) red else blue

    override fun choices(seat: Int): Set<Int> = buildSet {
        if (winner != null || seat !in 1..2) return@buildSet
        for (move in DuelMove.entries) if (fighter(seat).energy + move.energy >= 0) add(move.ordinal)
    }

    override fun resolve(red: Int, blue: Int): DuelPosition {
        val r = DuelMove.entries[red]
        val b = DuelMove.entries[blue]
        return DuelPosition(this.red.after(r, b), this.blue.after(b, r), round + 1)
    }

    override val reason get() = when {
        winner == null -> null
        red.hp == 0 && blue.hp == 0 -> "双方同时倒下，平局。"
        red.hp == 0 -> "红方生命归零。"
        blue.hp == 0 -> "蓝方生命归零。"
        else -> "满 $LIMIT 回合，剩余生命红方 ${red.hp} 点，蓝方 ${blue.hp} 点。"
    }

    companion object { const val LIMIT = 20 }
}
