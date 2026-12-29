package org.boardgames.prototype

import java.util.Collections

internal enum class QuoridorEnd { GOAL, REPETITION, MOVE_LIMIT }

internal object QuoridorRules {
    const val SIZE = 9
    const val CELLS = SIZE * SIZE
    const val WALL_GRID = SIZE - 1
    const val MOVE_LIMIT = 256
    private const val ANCHORS = WALL_GRID * WALL_GRID
    private const val VERTICAL_START = CELLS + ANCHORS
    internal val wallMoves = CELLS until VERTICAL_START + ANCHORS

    fun wallMove(anchor: Int, vertical: Boolean): Int {
        require(anchor in 0 until ANCHORS)
        return (if (vertical) VERTICAL_START else CELLS) + anchor
    }

    fun wallAnchor(move: Int): Int {
        require(isWall(move))
        return (move - CELLS) % ANCHORS
    }

    fun isVerticalWall(move: Int): Boolean = move in VERTICAL_START until VERTICAL_START + ANCHORS
    fun isWall(move: Int): Boolean = move in wallMoves

    internal fun isGoal(cell: Int, side: Int): Boolean = cell / SIZE == if (side == 1) 0 else SIZE - 1
}

internal class QuoridorPosition private constructor(
    private val first: Int,
    private val second: Int,
    private val layout: QuoridorLayout,
    val stock: List<Int>,
    private val ply: Int,
    override val turn: Int,
    override val winner: Int? = null,
    val end: QuoridorEnd? = null,
    private val previous: QuoridorPosition? = null,
    private val knownFirstPath: QuoridorPath? = null,
    private val knownSecondPath: QuoridorPath? = null,
) : TurnPosition {
    override val board: List<Int> by lazy {
        Collections.unmodifiableList(List(QuoridorRules.CELLS) { cell ->
            when (cell) {
                first -> 1
                second -> 2
                else -> 0
            }
        })
    }
    val walls: List<Int> get() = layout.walls

    private val firstPath: QuoridorPath by lazy { knownFirstPath ?: checkNotNull(layout.path(first, 1)) }
    private val secondPath: QuoridorPath by lazy { knownSecondPath ?: checkNotNull(layout.path(second, 2)) }

    override val legalMoves: Set<Int> by lazy {
        if (winner != null) emptySet() else Collections.unmodifiableSet(linkedSetOf<Int>().apply {
            visitPawnMoves(turn) { add(it) }
            if (stock[turn - 1] > 0) {
                for (move in QuoridorRules.wallMoves) if (wallError(move) == null) add(move)
            }
        })
    }

    fun wallError(move: Int): String? = checkWall(move).error

    override fun play(move: Int): QuoridorPosition? {
        if (winner != null) return null
        if (QuoridorRules.isWall(move)) {
            val check = checkWall(move)
            if (check.error != null) return null
            val nextStock = Collections.unmodifiableList(List(2) { stock[it] - if (it == turn - 1) 1 else 0 })
            // A wall always changes the set and stock irreversibly, so older repetitions are impossible.
            return after(first, second, layout.withWall(move), nextStock, null, check.firstPath, check.secondPath)
        }
        if (move !in 0 until QuoridorRules.CELLS) return null
        visitPawnMoves(turn) { landing ->
            if (landing == move) {
                return after(
                    if (turn == 1) move else first, if (turn == 2) move else second, layout, stock, this,
                    if (turn == 2) firstPath else null, if (turn == 1) secondPath else null,
                )
            }
        }
        return null
    }

    private fun after(
        nextFirst: Int,
        nextSecond: Int,
        nextLayout: QuoridorLayout,
        nextStock: List<Int>,
        history: QuoridorPosition?,
        nextFirstPath: QuoridorPath?,
        nextSecondPath: QuoridorPath?,
    ): QuoridorPosition {
        val nextTurn = 3 - turn
        val nextPly = ply + 1
        val reason = when {
            QuoridorRules.isGoal(if (turn == 1) nextFirst else nextSecond, turn) -> QuoridorEnd.GOAL
            repeats(nextFirst, nextSecond, nextTurn, history) -> QuoridorEnd.REPETITION
            nextPly == QuoridorRules.MOVE_LIMIT -> QuoridorEnd.MOVE_LIMIT
            else -> null
        }
        return QuoridorPosition(
            nextFirst, nextSecond, nextLayout, nextStock, nextPly, nextTurn,
            when (reason) {
                QuoridorEnd.GOAL -> turn
                null -> null
                else -> 0
            },
            reason, history, nextFirstPath, nextSecondPath,
        )
    }

    private fun repeats(nextFirst: Int, nextSecond: Int, nextTurn: Int, history: QuoridorPosition?): Boolean {
        var earlierMatches = 0
        var past = history
        while (past != null) {
            if (past.turn == nextTurn && past.first == nextFirst && past.second == nextSecond && ++earlierMatches == 2) {
                return true
            }
            past = past.previous
        }
        return false
    }

    internal fun pawnMoves(side: Int): List<Int> = buildList { visitPawnMoves(side) { add(it) } }

    internal fun hasGoalMove(side: Int): Boolean {
        visitPawnMoves(side) { if (QuoridorRules.isGoal(it, side)) return true }
        return false
    }

    internal fun distance(side: Int): Int = if (side == 1) firstPath.distance else secondPath.distance

    /** A wall missing both witness paths cannot increase either shortest-path length. */
    internal fun touchesShortestPath(move: Int): Boolean {
        val edges = wallEdges(move)
        return firstPath.touches(edges) || secondPath.touches(edges)
    }

    private inline fun visitPawnMoves(side: Int, visit: (Int) -> Unit) {
        val pawn = if (side == 1) first else second
        val opponent = if (side == 1) second else first
        for (direction in 0..3) {
            val neighbor = layout.openNeighbor(pawn, direction)
            if (neighbor < 0) continue
            if (neighbor != opponent) {
                visit(neighbor)
            } else {
                val jump = layout.openNeighbor(opponent, direction)
                if (jump >= 0) {
                    visit(jump)
                } else {
                    // The first two directions share an axis; the remaining two are perpendicular.
                    val sideways = if (direction < 2) 2 else 0
                    for (sideDirection in sideways..sideways + 1) {
                        val diagonal = layout.openNeighbor(opponent, sideDirection)
                        if (diagonal >= 0) visit(diagonal)
                    }
                }
            }
        }
    }

    private data class WallCheck(val error: String?, val firstPath: QuoridorPath? = null, val secondPath: QuoridorPath? = null)

    private fun checkWall(move: Int): WallCheck {
        if (winner != null) return WallCheck("对局已结束")
        if (!QuoridorRules.isWall(move)) return WallCheck("墙的位置超出棋盘")
        if (stock[turn - 1] == 0) return WallCheck("没有剩余的墙")
        val edges = wallEdges(move)
        if (layout.conflicts(move, edges)) return WallCheck("和已有墙重叠或交叉")
        val own = (if (turn == 1) firstPath else secondPath).let {
            if (it.touches(edges)) layout.path(if (turn == 1) first else second, turn, edges) else it
        } ?: return WallCheck("会封死自己的路线")
        val other = (if (turn == 1) secondPath else firstPath).let {
            if (it.touches(edges)) layout.path(if (turn == 1) second else first, 3 - turn, edges) else it
        } ?: return WallCheck("会封死对手的路线")
        return if (turn == 1) WallCheck(null, own, other) else WallCheck(null, other, own)
    }

    companion object {
        fun initial(): QuoridorPosition = QuoridorPosition(
            first = 76, second = 4, layout = QuoridorLayout(), stock = Collections.unmodifiableList(listOf(10, 10)),
            ply = 0, turn = 1,
        )
    }
}

private data class QuoridorEdges(val first: Int, val second: Int) {
    fun contains(edge: Int): Boolean = edge == first || edge == second
}

private fun wallEdges(move: Int): QuoridorEdges {
    val anchor = QuoridorRules.wallAnchor(move)
    val size = QuoridorRules.SIZE
    val cell = anchor / QuoridorRules.WALL_GRID * size + anchor % QuoridorRules.WALL_GRID
    // Each cell owns its right (even index) and down (odd index) undirected edges.
    return if (QuoridorRules.isVerticalWall(move)) QuoridorEdges(cell * 2, (cell + size) * 2)
    else QuoridorEdges(cell * 2 + 1, (cell + 1) * 2 + 1)
}

private class QuoridorPath(val distance: Int, private val edges: BooleanArray) {
    fun touches(wall: QuoridorEdges): Boolean = edges[wall.first] || edges[wall.second]
}

private class QuoridorLayout(
    val walls: List<Int> = emptyList(),
    private val blocked: BooleanArray = BooleanArray(QuoridorRules.CELLS * 2),
) {
    fun openNeighbor(cell: Int, direction: Int): Int {
        val index = cell * 4 + direction
        val neighbor = neighbors[index]
        return if (neighbor >= 0 && !blocked[edges[index]]) neighbor else -1
    }

    fun conflicts(move: Int, wall: QuoridorEdges): Boolean = blocked[wall.first] || blocked[wall.second] ||
        QuoridorRules.wallMove(QuoridorRules.wallAnchor(move), !QuoridorRules.isVerticalWall(move)) in walls

    fun withWall(move: Int): QuoridorLayout {
        val wall = wallEdges(move)
        val next = blocked.copyOf()
        next[wall.first] = true
        next[wall.second] = true
        return QuoridorLayout(Collections.unmodifiableList(walls + move), next)
    }

    /** BFS ignores the pawns and records one witness path, reusable if a later wall misses it. */
    fun path(start: Int, side: Int, extra: QuoridorEdges? = null): QuoridorPath? {
        val queue = IntArray(QuoridorRules.CELLS)
        val previousEdge = IntArray(QuoridorRules.CELLS) { -1 }
        var tail = 1
        var head = 0
        queue[0] = start
        previousEdge[start] = 0
        while (head < tail) {
            val at = queue[head++]
            if (QuoridorRules.isGoal(at, side)) {
                val path = BooleanArray(QuoridorRules.CELLS * 2)
                var distance = 0
                var cursor = at
                while (cursor != start) {
                    val link = previousEdge[cursor]
                    path[edges[link]] = true
                    cursor = link / 4
                    distance++
                }
                return QuoridorPath(distance, path)
            }
            for (direction in 0..3) {
                val link = at * 4 + direction
                val to = neighbors[link]
                if (to < 0 || previousEdge[to] >= 0) continue
                val edge = edges[link]
                if (blocked[edge] || extra?.contains(edge) == true) continue
                previousEdge[to] = link
                queue[tail++] = to
            }
        }
        return null
    }

    companion object {
        private const val SIZE = QuoridorRules.SIZE
        // Up, down, left, right. Entries of -1 are outside the board.
        private val neighbors = IntArray(QuoridorRules.CELLS * 4) { link ->
            val cell = link / 4
            when (link % 4) {
                0 -> if (cell >= SIZE) cell - SIZE else -1
                1 -> if (cell < QuoridorRules.CELLS - SIZE) cell + SIZE else -1
                2 -> if (cell % SIZE > 0) cell - 1 else -1
                else -> if (cell % SIZE < SIZE - 1) cell + 1 else -1
            }
        }
        private val edges = IntArray(neighbors.size) { link ->
            val cell = link / 4
            when (link % 4) {
                0 -> (cell - SIZE) * 2 + 1
                1 -> cell * 2 + 1
                2 -> (cell - 1) * 2
                else -> cell * 2
            }
        }
    }
}
