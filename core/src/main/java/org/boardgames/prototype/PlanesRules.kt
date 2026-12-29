package org.boardgames.prototype

import java.util.Collections
import kotlin.random.Random
import kotlin.random.asKotlinRandom

internal object PlanesRules {
    const val UNKNOWN = -1
    const val MISS = 0
    const val BODY = 1
    const val HEAD = 2

    // Two 64-bit masks cover the 100 cells. Only geometry is cached; no opponent map is stored here.
    class Plane(val head: Int, val direction: Int, val cells: List<Int>) {
        val low = cells.filter { it < 64 }.fold(0L) { bits, i -> bits or (1L shl i) }
        val high = cells.filter { it >= 64 }.fold(0L) { bits, i -> bits or (1L shl i) }
        fun overlaps(other: Plane) = low and other.low != 0L || high and other.high != 0L
    }

    private val shapes = buildList {
        for (head in 0..99) for (dir in 0..3) {
            val dx = intArrayOf(0, -1, 0, 1)[dir]
            val dy = intArrayOf(1, 0, -1, 0)[dir]
            val cells = buildList {
                for ((row, radius) in listOf(0, 2, 0, 1).withIndex()) for (col in -radius..radius) {
                    val x = head % 10 + dx * row + dy * col
                    val y = head / 10 + dy * row - dx * col
                    if (x in 0..9 && y in 0..9) add(y * 10 + x)
                }
            }
            if (cells.size == 10) add(Plane(head, dir, cells))
        }
    }

    fun plane(head: Int, direction: Int) = shapes.firstOrNull { it.head == head && it.direction == direction }
    fun randomFleet(random: Random): List<Plane> {
        val order = shapes.shuffled(random)
        for (a in order) for (b in order) if (!a.overlaps(b)) {
            val c = order.firstOrNull { !it.overlaps(a) && !it.overlaps(b) } ?: continue
            return listOf(a, b, c)
        }
        error("No fleet fits")
    }

    fun answer(fleet: List<Plane>, cell: Int) = when {
        fleet.any { it.head == cell } -> HEAD
        fleet.any { cell in it.cells } -> BODY
        else -> MISS
    }

    fun candidates(shots: List<Int>) = shapes.filter { p -> p.cells.all { cell ->
        when (shots[cell]) {
            UNKNOWN -> true
            HEAD -> cell == p.head
            BODY -> cell != p.head
            else -> false
        }
    } }

    /** Every hit must be covered, including wreckage. Stop after one witness for replay;
     * hard AI visits all consistent triples (66,816 even on an empty radar). */
    fun fleets(shots: List<Int>, visit: ((Plane, Plane, Plane) -> Unit)? = null): Boolean {
        val planes = candidates(shots)
        var low = 0L
        var high = 0L
        for (i in shots.indices) if (shots[i] > MISS) {
            if (i < 64) low = low or (1L shl i) else high = high or (1L shl i)
        }
        var found = false
        for (i in planes.indices) {
            val a = planes[i]
            for (j in i + 1 until planes.size) {
                val b = planes[j]
                if (a.overlaps(b)) continue
                val missingLow = low and (a.low or b.low).inv()
                val missingHigh = high and (a.high or b.high).inv()
                for (k in j + 1 until planes.size) {
                    val c = planes[k]
                    if (missingLow and c.low != missingLow || missingHigh and c.high != missingHigh ||
                        c.overlaps(a) || c.overlaps(b)) continue
                    if (visit == null) return true
                    visit(a, b, c)
                    found = true
                }
            }
        }
        return found
    }
}

/** The draft lives across navigation and reconnects, but cannot be edited once locked. */
internal class Hangar {
    var fleet = emptyList<PlanesRules.Plane>()
        private set
    var locked = false
        private set
    fun place(head: Int, direction: Int): Boolean {
        val p = PlanesRules.plane(head, direction) ?: return false
        if (locked || fleet.size == 3 || fleet.any(p::overlaps)) return false
        fleet = fleet + p
        return true
    }
    fun shuffle() { if (!locked) fleet = PlanesRules.randomFleet(java.security.SecureRandom().asKotlinRandom()) }
    fun undo() { if (!locked) fleet = fleet.dropLast(1) }
    fun lock() { if (fleet.size == 3) locked = true }
}

/** Two public radars indexed by shooter, not by host or screen orientation. */
internal class PlanesPosition private constructor(
    private val first: List<Int>, private val second: List<Int>,
    override val turn: Int, override val winner: Int?,
) : TurnPosition {
    fun shots(side: Int) = if (side == 1) first else second
    fun score(side: Int) = shots(side).count { it == PlanesRules.HEAD }
    override val board get() = shots(turn)
    override val legalMoves by lazy {
        if (winner != null) emptySet() else board.indices.filterTo(linkedSetOf()) { board[it] == PlanesRules.UNKNOWN }
    }
    override fun play(move: Int): PlanesPosition? {
        val cell = Reveal.cell(move)
        val answer = Reveal.value(move)
        if (answer !in 0..2 || cell !in legalMoves) return null
        val radar = Collections.unmodifiableList(board.toMutableList().apply { set(cell, answer) })
        if (!PlanesRules.fleets(radar)) return null
        val win = turn.takeIf { radar.count { it == PlanesRules.HEAD } == 3 }
        return if (turn == 1) PlanesPosition(radar, second, 2, win) else PlanesPosition(first, radar, 1, win)
    }
    companion object {
        fun initial() = PlanesPosition(List(100) { -1 }, List(100) { -1 }, 1, null)
    }
}
