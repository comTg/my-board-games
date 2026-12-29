package org.boardgames.prototype

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OriginalReplayTest {
    private class Match(val game: BoardGame, val hostSide: Int) {
        val id = "a".repeat(32)
        val guestSide = 3 - hostSide
        val host = BoardTable(BoardPosition.initial(game), hostSide, true, matchId = id)
        val guest = BoardTable(BoardPosition.initial(game), guestSide, false, matchId = id)
        private fun packet(kind: String) = JSONObject().put("kind", kind).put("id", id).put("game", game.wireId)
        fun snapshot() = JSONObject(host.snapshot(packet("snapshot")).toString())
        fun sync(kind: String = "sync") = JSONObject(guest.guestFrame(packet(kind)).toString())
        fun adopt(body: JSONObject): Boolean {
            val rebuilt = BoardSnapshot.read(body, id, game, guest.position) ?: return false
            return guest.adopt(body, rebuilt)
        }
        fun checkBoth() {
            val replay = BoardSnapshot.read(snapshot(), id, game)
            assertEquals(host.position, replay)
            assertEquals(host.position, guest.position)
            assertTrue(snapshot().toString().toByteArray().size < 8192)
        }
    }

    private val scripts = mapOf(
        BoardGame.ICE to listOf(24 to 17, 17 to 17),
        BoardGame.DUEL to listOf(1 to 4, 0 to 4, 4 to 4, 1 to 4),
    )

    @Test fun pairedRoundsWithEitherHostSurviveBackgroundingLostRepliesAndReorderedFrames() {
        for ((game, script) in scripts) for (side in 1..2) with(Match(game, side)) {
            assertTrue(adopt(snapshot()))
            for ((n, choices) in script.withIndex()) {
                val (r, b) = choices
                val local = if (side == 1) r else b
                val remote = if (side == 1) b else r
                val stale = snapshot()
                val staleGuest = sync()
                if (n % 2 == 0) {
                    assertTrue(guest.play(guestSide, remote))
                    val first = sync()
                    assertTrue(first.has("lock"))
                    assertFalse(first.has("salt") || first.has("choice") || first.has("cell"))
                    host.receiveGuest(first)
                    assertTrue(host.locks!!.peerLocked)
                    assertEquals(first.getString("lock"), sync().getString("lock"))
                    assertTrue(adopt(stale))
                    assertFalse(guest.play(guestSide, remote))
                }
                assertTrue(host.play(hostSide, local))
                assertFalse(host.play(hostSide, local))
                val committed = snapshot()
                assertTrue(committed.has("lock"))
                assertFalse(committed.has("choice") || committed.has("cell") || committed.has("salt"))
                assertEquals(n, committed.getJSONArray("moves").length())
                assertEquals(committed.getString("lock"), snapshot().getString("lock"))
                assertTrue(adopt(committed))
                assertTrue(adopt(stale))
                assertTrue(guest.locks!!.peerLocked)
                if (n % 2 == 1) assertTrue(guest.play(guestSide, remote))
                val reveal = sync()
                assertEquals(remote, reveal.getInt("choice"))
                assertEquals(reveal.getString("salt"), sync().getString("salt"))
                host.receiveGuest(reveal)
                host.receiveGuest(reveal)
                host.receiveGuest(staleGuest)
                assertEquals(n + 1, host.position.moves.size)
                assertEquals(RoundPosition.pair(r, b), host.position.moves.last())
                assertTrue(adopt(snapshot()))
                assertTrue(adopt(snapshot()))
                assertFalse(adopt(stale))
                checkBoth()
            }
            assertEquals(if (game == BoardGame.DUEL) 1 else 2, guest.position.winner)
            assertFalse(host.play(hostSide, 0))
            assertFalse(guest.play(guestSide, 0))
        }
    }

    @Test fun neitherEndpointCanSubstituteChoicesOrRewriteAConfirmedPrefix() = with(Match(BoardGame.DUEL, 1)) {
        assertTrue(guest.play(2, 1))
        host.receiveGuest(sync())
        assertTrue(host.play(1, 0))
        assertTrue(adopt(snapshot()))
        assertFalse(adopt(snapshot().put("lock", "0".repeat(64))))
        host.receiveGuest(sync().put("choice", 2))
        host.receiveGuest(sync().put("salt", "bad"))
        host.receiveGuest(sync().put("lock", "b".repeat(64)))
        assertEquals(0, host.position.revision)
        host.receiveGuest(sync())
        assertEquals(1, host.position.revision)
        assertFalse(adopt(snapshot().put("proof", "bad")))
        assertFalse(adopt(snapshot().put("guest", 1)))
        for (event in listOf(0, 5, Int.MIN_VALUE, Int.MAX_VALUE, RoundPosition.pair(1, 1), RoundPosition.pair(0, 4))) {
            assertFalse(adopt(snapshot().put("moves", JSONArray(listOf(event)))))
        }
        assertFalse(adopt(snapshot().put("moves", JSONArray(listOf(RoundPosition.pair(0, 1), RoundPosition.pair(0, 0))))))
        // The first response was lost; the host is already locked for the next round.
        assertTrue(host.play(1, 2))
        assertTrue(adopt(snapshot()))
        assertTrue(guest.locks!!.peerLocked)
        assertFalse(adopt(snapshot().put("moves", JSONArray(listOf(RoundPosition.pair(1, 1))))))
        assertTrue(guest.play(2, 4))
        host.receiveGuest(sync())
        assertTrue(adopt(snapshot()))
        checkBoth()
    }

    @Test fun resigningWhileLockedDoesNotRevealOrSettleAnExtraRound() {
        for (game in scripts.keys) for (side in 1..2) with(Match(game, side)) {
            assertTrue(guest.play(guestSide, (guest.position.rules as RoundPosition).choices(guestSide).first()))
            assertTrue(host.play(side, (host.position.rules as RoundPosition).choices(side).first()))
            assertTrue(adopt(snapshot()))
            assertFalse(adopt(snapshot().put("resigned", guestSide)))
            val request = sync("resign")
            assertFalse(request.has("choice") || request.has("salt"))
            host.receiveGuest(request)
            assertTrue(adopt(snapshot()))
            assertTrue(adopt(snapshot()))
            assertNull(guest.locks!!.mine)
            assertEquals(guestSide, guest.position.resigned)
            assertTrue(guest.position.moves.isEmpty())
            checkBoth()
        }
    }

    @Test fun identicalChoicesRemainPrivateAndSettleOnceUntilTheRoundLimit() {
        for (game in scripts.keys) with(Match(game, 1)) {
            val seen = mutableSetOf<String>()
            repeat(game.maxMoves) {
                assertTrue(host.play(1, if (game == BoardGame.ICE) 31 else 2))
                val frame = snapshot()
                assertTrue(seen.add(frame.getString("lock")))
                assertTrue(adopt(frame))
                assertTrue(guest.play(2, if (game == BoardGame.ICE) 17 else 2))
                val reveal = sync()
                host.receiveGuest(reveal)
                host.receiveGuest(reveal)
                assertTrue(adopt(snapshot()))
                checkBoth()
            }
            assertEquals(0, guest.position.winner)
            assertEquals(game.maxMoves, guest.position.revision)
            val extra = guest.position.moves + guest.position.moves.last()
            assertNull(BoardSnapshot.read(snapshot().put("moves", JSONArray(extra)), id, game))
        }
    }

    @Test fun pastureSyncReconstructsTheWholeFlockAndRejectsStaleMovesAndIllegalHistory() {
        val script = listOf(6 to 4, 0 to 2, 4 to 3, 48 to 46, 42 to 44, 46 to 39, 44 to 38)
        for (side in 1..2) with(Match(BoardGame.PASTURE, side)) {
            for ((from, to) in script) {
                val move = PastureRules.encode(from, to)
                val before = snapshot()
                if (host.position.turn == hostSide) assertTrue(host.play(hostSide, move))
                else {
                    val request = sync().put("kind", "move").put("cell", move)
                    host.receiveGuest(request)
                    host.receiveGuest(request)
                }
                assertTrue(adopt(snapshot()))
                assertFalse(adopt(before))
                checkBoth()
            }
            assertEquals(1, guest.position.winner)
            assertEquals(7, guest.position.board.count { it == 1 })
            for (bad in listOf(listOf(-1), listOf(PastureRules.encode(6, 24)), host.position.moves + 0)) {
                assertNull(BoardSnapshot.read(snapshot().put("moves", JSONArray(bad)), id, game))
            }
        }
    }
}
