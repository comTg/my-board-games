package org.boardgames.prototype

/** The five commands of a round; the ball holder uses the first three, the defender the last three. */
internal enum class FootballKind(val code: Int) {
    MOVE(0), GUARD(1), SHOOT(2), TACKLE(3), BLOCK(4);

    fun title(holder: Boolean) = when (this) {
        MOVE -> if (holder) "带球" else "补位"
        GUARD -> "护球"
        SHOOT -> "射门"
        TACKLE -> "抢断"
        BLOCK -> "封堵"
    }

    companion object {
        fun fromCode(code: Int) = entries.firstOrNull { it.code == code }
    }
}

/** `cell` is a pitch cell index, or the goal row 1..3 for a shot. */
internal data class FootballCommand(val kind: FootballKind, val cell: Int = -1) {
    fun code() = kind.code * 64 + (cell + 1)

    companion object {
        fun fromCode(code: Int): FootballCommand? {
            val kind = FootballKind.fromCode(code / 64) ?: return null
            return FootballCommand(kind, code % 64 - 1)
        }
    }
}

internal enum class FootballEnd { THREE_GOALS, ROUND_LIMIT, RESIGN }

/**
 * One round of play. Both commands are settled together, so a round contributes two codes to
 * [rounds] and [revision] counts rounds rather than moves.
 */
internal data class FootballPosition(
    val first: Int,
    val p1: Int,
    val p2: Int,
    val holder: Int,
    val score1: Int,
    val score2: Int,
    val round: Int,
    val cd1: Boolean,
    val cd2: Boolean,
    val rounds: List<Int>,
    val winner: Int? = null,
    val resigned: Int? = null,
    val end: FootballEnd? = null,
) {
    val revision: Int get() = rounds.size / 2 + if (resigned != null) 1 else 0

    fun cell(side: Int) = if (side == 1) p1 else p2
    fun score(side: Int) = if (side == 1) score1 else score2
    fun cooldown(side: Int) = if (side == 1) cd1 else cd2
}

/** `null` for shoot or tackle means the command is unavailable this round; [whyShoot]/[whyTackle] say why. */
internal data class FootballLegal(
    val move: List<Int>,
    val guard: Boolean,
    val shoot: List<Int>?,
    val tackle: List<Int>?,
    val block: List<Int>,
    val whyShoot: String?,
    val whyTackle: String?,
)

internal data class FootballOutcome(
    val holder: Int,
    val defender: Int,
    val holderCommand: FootballCommand,
    val defenderCommand: FootballCommand,
    val fromHolder: Int,
    val fromDefender: Int,
    val toHolder: Int,
    val toDefender: Int,
    val blockCell: Int?,
    val tackleCell: Int?,
    val tackleHit: Boolean,
    val tackled: Boolean,
    val path: List<Int>?,
    val intercept: Int?,
    val goal: Boolean,
    val cancelled: Boolean,
    val kickoff: Boolean,
    val next: FootballPosition,
)

/** One sentence per resolution step plus the parts of a text recap; names come from the caller. */
internal data class FootballRecap(
    val steps: List<String>,
    val parts: Map<Int, String>,
    val tail: String,
    val banner: String?,
) {
    fun text(first: Int = 1) = "${parts.getValue(first)}；${parts.getValue(3 - first)}。$tail"
}

/**
 * Simultaneous-turn football on a 7 × 5 pitch. Columns A–G run along the attack axis, rows 1–5
 * across it; side 1 attacks towards G and side 2 towards A. Rendering may transpose the pitch.
 */
internal object FootballRules {
    const val COLS = 7
    const val ROWS = 5
    const val MAX_ROUNDS = 24
    const val GOALS_TO_WIN = 3
    val GOAL_ROWS = listOf(1, 2, 3)
    val GOAL_NAMES = listOf("左角", "中路", "右角")

    fun dir(side: Int) = if (side == 1) 1 else -1
    fun other(side: Int) = 3 - side
    fun label(cell: Int) = "${'A' + cell % COLS}${cell / COLS + 1}"
    fun inside(cell: Int) = cell in 0 until COLS * ROWS

    fun adjacent(cell: Int): List<Int> {
        val column = cell % COLS
        val row = cell / COLS
        return buildList {
            if (column + 1 < COLS) add(cell + 1)
            if (column - 1 >= 0) add(cell - 1)
            if (row + 1 < ROWS) add(cell + COLS)
            if (row - 1 >= 0) add(cell - COLS)
        }
    }

    /** The two columns in front of the goal a side attacks. */
    fun zone(dir: Int) = if (dir > 0) listOf(COLS - 2, COLS - 1) else listOf(0, 1)
    fun inZone(cell: Int, dir: Int) = cell % COLS in zone(dir)

    private fun kickoffCell() = 2 * COLS + 3
    private fun kickoffGuard(holder: Int) = 2 * COLS + 3 + 2 * dir(holder)

    fun initial(first: Int): FootballPosition = FootballPosition(
        first = first,
        p1 = if (first == 1) kickoffCell() else kickoffGuard(first),
        p2 = if (first == 2) kickoffCell() else kickoffGuard(first),
        holder = first, score1 = 0, score2 = 0, round = 1,
        cd1 = false, cd2 = false, rounds = emptyList(),
    )

    /** Cells a shot travels through, excluding the shooter's own cell and ending before the goal. */
    fun shotPath(from: Int, goalRow: Int, dir: Int): List<Int> {
        var column = from % COLS
        var row = from / COLS
        val line = if (dir > 0) COLS - 1 else 0
        val second = if (dir > 0) COLS - 2 else 1
        val cells = mutableListOf<Int>()
        if (column == second) {
            column = line
            row += goalRow.compareTo(row)
            cells += row * COLS + column
        }
        while (row != goalRow) {
            row += goalRow.compareTo(row)
            cells += row * COLS + column
        }
        return cells
    }

    fun legal(state: FootballPosition, side: Int): FootballLegal {
        val cells = adjacent(state.cell(side))
        if (state.holder == side) {
            val canShoot = inZone(state.cell(side), dir(side))
            return FootballLegal(cells, true, if (canShoot) GOAL_ROWS else null, null, emptyList(),
                if (canShoot) null else "进入对方门前两列才能射门", null)
        }
        val cooling = state.cooldown(side)
        return FootballLegal(cells, false, null, if (cooling) null else cells, cells, null,
            if (cooling) "上一回合抢断落空，本回合只能补位或封堵" else null)
    }

    fun commands(state: FootballPosition, side: Int): List<FootballCommand> {
        val options = legal(state, side)
        return buildList {
            options.move.forEach { add(FootballCommand(FootballKind.MOVE, it)) }
            if (options.guard) add(FootballCommand(FootballKind.GUARD))
            options.shoot?.forEach { add(FootballCommand(FootballKind.SHOOT, it)) }
            options.tackle?.forEach { add(FootballCommand(FootballKind.TACKLE, it)) }
            options.block.forEach { add(FootballCommand(FootballKind.BLOCK, it)) }
        }
    }

    fun isLegal(state: FootballPosition, side: Int, command: FootballCommand): Boolean {
        if (state.winner != null || side !in 1..2) return false
        val options = legal(state, side)
        return when (command.kind) {
            FootballKind.MOVE -> command.cell in options.move
            FootballKind.GUARD -> options.guard
            FootballKind.SHOOT -> options.shoot?.contains(command.cell) == true
            FootballKind.TACKLE -> options.tackle?.contains(command.cell) == true
            FootballKind.BLOCK -> command.cell in options.block
        }
    }

    /** Settles one round: moves, then the tackle, then the shot. Null when a command is illegal. */
    fun resolve(state: FootballPosition, c1: FootballCommand, c2: FootballCommand): FootballOutcome? {
        if (state.winner != null) return null
        val holder = state.holder
        val defender = other(holder)
        val hc = if (holder == 1) c1 else c2
        val dc = if (defender == 1) c1 else c2
        if (!isLegal(state, holder, hc) || !isLegal(state, defender, dc)) return null

        val h0 = state.cell(holder)
        val d0 = state.cell(defender)
        val hd = if (hc.kind == FootballKind.MOVE) hc.cell else h0
        val dd = if (dc.kind == FootballKind.MOVE) dc.cell else d0
        var toHolder = hd
        var toDefender = dd
        if (hd == dd || (hd == d0 && dd == h0)) {
            toHolder = h0
            toDefender = d0
        } else {
            if (hd == d0 && dd == d0) toHolder = h0
            if (dd == h0 && hd == h0) toDefender = d0
        }

        var tackled = false
        var tackleHit = false
        var cd1 = false
        var cd2 = false
        if (dc.kind == FootballKind.TACKLE) {
            tackleHit = dc.cell == toHolder && hc.kind != FootballKind.GUARD
            if (tackleHit) tackled = true else if (defender == 1) cd1 = true else cd2 = true
        }

        var path: List<Int>? = null
        var intercept: Int? = null
        var goal = false
        var cancelled = false
        if (hc.kind == FootballKind.SHOOT) {
            if (tackled) {
                cancelled = true
            } else {
                path = shotPath(toHolder, hc.cell, dir(holder))
                intercept = path.firstOrNull { it == toDefender || (dc.kind == FootballKind.BLOCK && it == dc.cell) }
                goal = intercept == null
            }
        }

        var ball = state.holder
        var score1 = state.score1
        var score2 = state.score2
        if (tackled || intercept != null) ball = defender
        if (goal) if (holder == 1) score1++ else score2++

        var p1 = if (holder == 1) toHolder else toDefender
        var p2 = if (holder == 2) toHolder else toDefender
        var round = state.round
        var winner: Int? = null
        var end: FootballEnd? = null
        var kickoff = false
        if ((if (holder == 1) score1 else score2) >= GOALS_TO_WIN) {
            winner = holder
            end = FootballEnd.THREE_GOALS
        } else if (state.round >= MAX_ROUNDS) {
            winner = when {
                score1 == score2 -> 0
                score1 > score2 -> 1
                else -> 2
            }
            end = FootballEnd.ROUND_LIMIT
        } else {
            if (goal) {
                ball = defender
                val guardCell = kickoffGuard(defender)
                val holderCell = kickoffCell()
                p1 = if (defender == 1) holderCell else guardCell
                p2 = if (defender == 2) holderCell else guardCell
                cd1 = false
                cd2 = false
                kickoff = true
            }
            round = state.round + 1
        }

        val next = FootballPosition(
            first = state.first, p1 = p1, p2 = p2, holder = ball,
            score1 = score1, score2 = score2, round = round, cd1 = cd1, cd2 = cd2,
            rounds = state.rounds + c1.code() + c2.code(), winner = winner, end = end,
        )
        return FootballOutcome(
            holder = holder, defender = defender, holderCommand = hc, defenderCommand = dc,
            fromHolder = h0, fromDefender = d0, toHolder = toHolder, toDefender = toDefender,
            blockCell = dc.cell.takeIf { dc.kind == FootballKind.BLOCK },
            tackleCell = dc.cell.takeIf { dc.kind == FootballKind.TACKLE },
            tackleHit = tackleHit, tackled = tackled, path = path, intercept = intercept,
            goal = goal, cancelled = cancelled, kickoff = kickoff, next = next,
        )
    }

    fun resign(state: FootballPosition, side: Int): FootballPosition? =
        if (state.winner != null || side !in 1..2) null
        else state.copy(winner = other(side), resigned = side, end = FootballEnd.RESIGN)

    /** Replays a settled match; null when any recorded command is illegal or the match runs long. */
    fun restore(first: Int, rounds: List<Int>, resigned: Int?): FootballPosition? {
        if (first !in 1..2 || rounds.size % 2 != 0 || rounds.size / 2 > MAX_ROUNDS) return null
        var state = initial(first)
        for (index in rounds.indices step 2) {
            val c1 = FootballCommand.fromCode(rounds[index]) ?: return null
            val c2 = FootballCommand.fromCode(rounds[index + 1]) ?: return null
            state = resolve(state, c1, c2)?.next ?: return null
        }
        return if (resigned == null) state else resign(state, resigned)
    }

    fun reason(state: FootballPosition) = when (state.end) {
        FootballEnd.THREE_GOALS -> "先得 3 球"
        FootballEnd.ROUND_LIMIT -> if (state.winner == 0) "第 24 回合结束，同分平局" else "第 24 回合结束，比分领先"
        FootballEnd.RESIGN -> "认输"
        null -> ""
    }

    /** Builds the sentences the reveal and the text recap show; `name` turns a side into a display name. */
    fun describe(outcome: FootballOutcome, name: (Int) -> String): FootballRecap {
        val holder = outcome.holder
        val defender = outcome.defender
        fun from(side: Int) = if (side == holder) outcome.fromHolder else outcome.fromDefender
        fun to(side: Int) = if (side == holder) outcome.toHolder else outcome.toDefender
        fun verb(side: Int) = if (side == holder) "带球" else "补位"
        fun moved(side: Int) = if (from(side) == to(side)) "${name(side)}留在 ${label(from(side))}"
            else "${name(side)}${verb(side)}到 ${label(to(side))}"

        val steps = mutableListOf("① 移动：${moved(holder)}；${moved(defender)}。")
        outcome.tackleCell?.let {
            steps += "② 抢断：${name(defender)}抢 ${label(it)}，" +
                if (outcome.tackleHit) "命中，球权易手。" else "落空，下回合不能抢断。"
        }
        if (outcome.holderCommand.kind == FootballKind.SHOOT) {
            steps += if (outcome.cancelled) {
                "③ 射门：起脚前被抢断，这一脚取消。"
            } else {
                val walk = listOf(label(outcome.toHolder)) + outcome.path.orEmpty().map(::label)
                val stop = outcome.intercept?.let { walk.indexOf(label(it)) }
                val cut = if (stop == null) walk + "入门" else walk.take(stop + 1)
                "③ 射门：${cut.joinToString(" → ")}，" + if (outcome.goal) "进球。" else "被拦下，球权易手。"
            }
        }

        fun part(side: Int): String {
            val command = if (side == holder) outcome.holderCommand else outcome.defenderCommand
            val who = name(side)
            return when (command.kind) {
                FootballKind.MOVE -> if (from(side) == to(side)) {
                    "${who}想${verb(side)}到 ${label(command.cell)}，留在 ${label(from(side))}"
                } else "${who}${verb(side)}到 ${label(to(side))}"
                FootballKind.GUARD -> "${who}护球"
                FootballKind.SHOOT -> "${who}射门（${GOAL_NAMES[command.cell - 1]}）"
                FootballKind.TACKLE -> "${who}抢断 ${label(command.cell)}"
                FootballKind.BLOCK -> "${who}封堵 ${label(command.cell)}"
            }
        }

        var tail = ""
        outcome.tackleCell?.let {
            tail += if (outcome.tackleHit) "抢断成功，球权易手。" else "抢断落空，下回合不能抢断。"
        }
        if (outcome.intercept != null) tail += "球路被拦下，球权易手。"
        if (outcome.goal) tail += "进球！比分 ${outcome.next.score1} : ${outcome.next.score2}。"
        if (outcome.next.end != null) tail += "${reason(outcome.next)}。"

        return FootballRecap(
            steps = steps,
            parts = mapOf(1 to part(1), 2 to part(2)),
            tail = tail,
            banner = if (outcome.kickoff) "进球！由${name(defender)}开球" else null,
        )
    }
}
