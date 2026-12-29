package org.boardgames.prototype

import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HiddenReplayTest {
    private val id = "a".repeat(32)
    private val games = listOf(BoardGame.PLANES, BoardGame.BANQI, BoardGame.MINES)
    private fun packet(game: BoardGame, kind: String) = JSONObject().put("game", game.wireId).put("id", id).put("kind", kind)
    private fun wire(frame: JSONObject) = JSONObject(frame.toString())

    private inner class Pairing(val game: BoardGame, val seat: Int, seed: Int = 11) {
        val host = BoardTable(BoardPosition.initial(game), seat, true, random = Random(seed))
        val guest = BoardTable(BoardPosition.initial(game), 3 - seat, false)
        fun snapshot() = wire(host.snapshot(packet(game, "snapshot")))
        fun adopt(body: JSONObject = snapshot()): Boolean {
            val next = BoardSnapshot.read(body, id, game) ?: return false
            return guest.adopt(body, next)
        }
        fun sync() {
            host.receiveGuest(wire(guest.guestFrame(packet(game, "sync"))))
            assertTrue(adopt())
            assertEquals(host.position.moves, guest.position.moves)
            assertEquals(host.position.board, guest.position.board)
            assertEquals(host.position.winner, guest.position.winner)
            assertEquals(host.position.turn, guest.position.turn)
        }
        fun lock() {
            for (table in listOf(host, guest)) table.hangar?.apply {
                for (i in listOf(2, 17, 63)) assertTrue(place(i, 0))
                lock()
            }
            sync()
        }
        fun play(action: Int) {
            val before = host.position.revision
            if (host.position.turn == seat) {
                assertTrue(host.play(seat, action))
                assertTrue(adopt())
            } else {
                val move = wire(guest.guestFrame(packet(game, "move").put("cell", action)))
                host.receiveGuest(move)
                host.receiveGuest(move)
            }
            sync()
            assertEquals(before + 1, host.position.revision)
        }
    }

    @Test fun noDealInStartSyncOrSnapshotEvenAfterAReveal() {
        for (game in games) for (seat in 1..2) {
            val pair = Pairing(game, seat)
            val other = Pairing(game, seat, 71)
            assertEquals(pair.snapshot().toString(), other.snapshot().toString())
            assertTrue(pair.adopt())
            val fields = setOf("game", "kind", "id", "moves", "resigned", "guest") +
                if (game == BoardGame.PLANES) setOf("ready", "target") else emptySet()
            pair.lock()
            assertEquals(fields, pair.snapshot().keys().asSequence().toSet())
            assertEquals(0, pair.snapshot().getJSONArray("moves").length())
            pair.play(0)
            val body = pair.snapshot()
            assertEquals(fields, body.keys().asSequence().toSet())
            assertEquals(3 - seat, BoardSnapshot.readGuest(body))
            val event = body.getJSONArray("moves").getInt(0)
            assertEquals(0, Reveal.cell(event))
            val value = when (game) {
                BoardGame.PLANES -> PlanesRules.MISS
                BoardGame.MINES -> pair.host.position.board[0]
                else -> BanqiRules.code(pair.host.position.board[0])
            }
            assertEquals(value, Reveal.value(event))
            pair.sync()
            assertEquals(body.toString(), pair.snapshot().toString())
            assertEquals(1, body.getJSONArray("moves").length())
            assertThrows(IllegalArgumentException::class.java) { BoardTable(pair.guest.position, seat, host = true) }
            val keys = wire(pair.guest.guestFrame(packet(game, "sync"))).keys().asSequence().toSet()
            assertEquals(setOf("game", "kind", "id", "rev") + if (game == BoardGame.PLANES) setOf("ready") else emptySet(), keys)
            assertNull(BoardSnapshot.read(body, "other", game))
            assertFalse(pair.adopt(body.put("moves", org.json.JSONArray().put(Reveal.event(1, 0)))))
        }
    }

    @Test fun noProbingBeforeLockOrChangingTheTargetWhileFeedbackIsInFlight() {
        val p = Pairing(BoardGame.PLANES, 1)
        assertFalse(p.host.play(1, 2))
        p.lock()
        assertTrue(p.host.play(1, 2))
        val shot = p.snapshot()
        assertTrue(p.adopt(shot))
        assertFalse(p.host.play(1, 17))
        assertFalse(p.adopt(wire(shot).put("target", 17)))
        assertFalse(p.adopt(wire(shot).put("target", -1)))
        val response = wire(p.guest.guestFrame(JSONObject().put("status", "ok")))
        assertEquals(setOf("status", "rev", "ready", "feedback"), response.keys().asSequence().toSet())
        assertEquals(Reveal.event(2, PlanesRules.HEAD), response.getInt("feedback"))
        p.host.receiveGuest(wire(response).put("feedback", Reveal.event(17, 2)))
        assertEquals(0, p.host.position.revision)
        // Lost acknowledgement, background, then another snapshot and a late duplicate.
        assertTrue(p.adopt())
        p.sync()
        p.host.receiveGuest(response)
        assertEquals(1, p.host.position.revision)
        assertFalse(p.adopt(shot))
        assertFalse(p.adopt(p.snapshot().put("ready", false)))
    }

    @Test fun noForgedRevealsOrRepeatedShotsAndBothSeatsCanFinish() {
        for (seat in 1..2) {
            val p = Pairing(BoardGame.PLANES, seat)
            p.lock()
            for (action in listOf(2, 0, 17, 1, 63)) p.play(action)
            assertEquals(1, p.guest.position.winner)
            assertFalse(p.host.play(2, 3))
            val moves = p.host.position.moves
            assertNull(BoardPosition.restore(BoardGame.PLANES, moves.take(2) + moves.first(), null))
            assertNull(BoardPosition.restore(BoardGame.PLANES, moves + 100, null))
        }
        for (game in games) {
            val p = Pairing(game, 2)
            p.lock()
            p.host.receiveGuest(p.guest.guestFrame(packet(game, "move").put("cell", Reveal.event(0, 1))))
            assertEquals(0, p.host.position.revision)
            p.host.receiveGuest(p.guest.guestFrame(packet(game, "resign")))
            p.sync()
            assertEquals(2, p.guest.position.winner)
        }
    }

    @Test fun aGuestCannotBeAssignedAnActionItDidNotSubmit() {
        for (game in games) {
            val pair = Pairing(game, 2)
            pair.lock()
            assertTrue(pair.host.play(1, 0))
            assertFalse(pair.adopt())
            val request = wire(pair.guest.guestFrame(packet(game, "move").put("cell", 0)))
            assertFalse(request.has("moves"))
            assertFalse(request.has("feedback"))
            assertFalse(pair.adopt(pair.snapshot().put("guest", 2)))
            assertTrue(pair.adopt())
        }
        val p = Pairing(BoardGame.PLANES, 1)
        p.lock()
        assertTrue(p.host.play(1, 2))
        assertTrue(p.adopt())
        // Replacing a head with a geometrically possible miss disagrees with this defender's fleet.
        val falseReport = p.snapshot().put("target", -1).put("moves", org.json.JSONArray().put(Reveal.event(2, 0)))
        assertFalse(p.adopt(falseReport))
        assertEquals(0, p.guest.position.revision)
        p.sync()
        assertEquals(1, p.guest.position.revision)
    }

    @Test fun realGuestNeverSeesAnUnchosenSquareAndReconnectDoesNotRedeal() {
        for (game in games.drop(1)) for (seat in 1..2) {
            val pair = Pairing(game, seat)
            val reference = Pairing(game, seat)
            val random = Random(123)
            while (pair.host.position.winner == null) {
                val action = pair.host.position.legalMoves.random(random)
                pair.play(action)
                pair.sync()
                reference.play(action)
                assertEquals(reference.host.position.moves, pair.guest.position.moves)
                assertTrue(pair.snapshot().toString().toByteArray().size < 8192)
            }
            assertEquals(pair.host.position.winner, pair.guest.position.winner)
        }
    }
}
