package org.boardgames.prototype

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MatchRecoveryTest {
    private class Match(game: BoardGame, id: String = "room", host: Boolean = true) :
        OnlineMatch(id, "friend", host, QijianInviteType.DIRECT, game) {
        override var over = false
    }

    private val gone get() = JSONObject().put("status", "gone")

    @Test fun onlyAnExplicitCurrentGoneCanReleaseALiveMatch() {
        for (game in BoardGame.entries) {
            val match = Match(game)
            val first = match.contact
            assertFalse(match.failed(first, null, 100))
            assertEquals(QijianConnection.RECONNECTING, match.connection(true, 101))
            for (status in listOf("wait", "invalid", "offline", "busy")) {
                assertFalse(match.failed(first, JSONObject().put("status", status), 200))
            }
            assertFalse(match.failed(first, gone.put("kind", "snapshot"), 300))
            assertEquals(QijianConnection.LOST, match.connection(false, 20_100))
            match.seen()
            assertFalse(match.failed(first, gone, 21_000))
            assertFalse(match.failed(first, null, 22_000))
            assertEquals(QijianConnection.ONLINE, match.connection(true, 22_001))
            assertTrue(match.failed(match.contact, gone, 23_000))
            match.over = true
            assertFalse(match.failed(match.contact, gone, 23_500))
        }
    }

    @Test fun repeatedPauseAndRetryDoNotPostponeTheExitOrAcceptStaleFailures() {
        val match = Match(BoardGame.BOXES)
        match.checking = true
        match.pending = true
        val ticket = match.contact
        match.pause(300)
        match.pause(800)
        assertFalse(match.pending)
        assertFalse(match.checking)
        assertFalse(match.failed(ticket, gone, 900))
        assertFalse(match.failed(match.contact, null, 20_299))
        assertEquals(QijianConnection.RECONNECTING, match.connection(true, 20_299))
        assertEquals(QijianConnection.LOST, match.connection(true, 20_300))
        match.seen()
        assertTrue(match.connected)
    }

    @Test fun lateSyncFindsTheOriginalPublicReplyAcrossRoomAndGameChanges() {
        val history = MatchHistory()
        val games = listOf(BoardGame.ICE, BoardGame.MINES, BoardGame.FOOTBALL, BoardGame.KALAH)
        fun reply(game: BoardGame, kind: String, peer: String = "friend", now: Long = 10) =
            history.reply(game.wireId, peer, game, kind, false, now)
        for (game in games) {
            val match = Match(game, game.wireId).apply { over = true }
            val body = JSONObject().put("id", game.wireId).put("resigned", 1)
            history.remember(match, body, 0)
            body.put("resigned", 2)
        }
        for (game in games) {
            val kind = if (game == BoardGame.FOOTBALL) "fball_sync" else "sync"
            assertEquals(1, reply(game, kind).getInt("resigned"))
            assertEquals("gone", reply(game, kind, "other").getString("status"))
            assertEquals("gone", reply(game, "snapshot").getString("status"))
        }
        val footballGuest = Match(BoardGame.FOOTBALL, "guest", host = false).apply { over = true }
        history.remember(footballGuest, JSONObject().put("resigned", 2), 0)
        assertEquals(2, history.reply("guest", "friend", BoardGame.FOOTBALL, "fball_ping", false, 10).getInt("resigned"))
        assertEquals("wait", history.reply("joining", "friend", BoardGame.ICE, "snapshot", true, 10).getString("status"))
        assertEquals("gone", history.reply("ice", "friend", BoardGame.DUEL, "sync", false, 10).getString("status"))
        assertEquals("gone", reply(BoardGame.ICE, "sync", now = 30 * 60_000L).getString("status"))
    }

    @Test fun historyEvictsOnlyTheOldestResultAndRejectsUnfinishedTables() {
        val history = MatchHistory()
        val game = BoardGame.BANQI
        assertThrows(IllegalArgumentException::class.java) { history.remember(Match(game), JSONObject(), 0) }
        for (n in 0..16) {
            val match = Match(game, "room$n").apply { over = true }
            history.remember(match, JSONObject().put("seq", n), n.toLong())
        }
        fun read(n: Int) = history.reply("room$n", "friend", game, "sync", false, 100)
        assertEquals("gone", read(0).getString("status"))
        for (n in 1..16) assertEquals(n, read(n).getInt("seq"))
    }

    @Test fun unconfirmedGuestResignationIsRejectedInEveryGameAndBothSeats() {
        for (game in BoardGame.entries) for (seat in 1..2) {
            if (game == BoardGame.FOOTBALL) {
                val football = FootballSession("id", seat, 1)
                assertFalse(football.adopt(1, emptyList(), seat))
                assertFalse(football.over)
                assertTrue(football.adopt(1, emptyList(), 3 - seat))
                assertEquals(seat, football.position.winner)
                continue
            }
            val start = BoardPosition.initial(game)
            val host = BoardTable(start, 3 - seat, true, matchId = "id")
            val guest = BoardTable(start, seat, false, matchId = "id")
            val forged = host.snapshot(JSONObject()).put("resigned", seat)
            assertFalse("$game/$seat", guest.adopt(forged, start.resign(seat)!!))
            assertSame(start, guest.position)
            guest.guestFrame(JSONObject().put("kind", "resign")) // dropped
            val retry = guest.guestFrame(JSONObject().put("kind", "sync"))
            assertEquals("resign", retry.getString("kind"))
            host.receiveGuest(retry)
            host.receiveGuest(retry)
            assertTrue(guest.adopt(host.snapshot(JSONObject()), host.position))
            assertTrue(guest.adopt(host.snapshot(JSONObject()), host.position))
            assertFalse(guest.resigning)
            assertEquals(seat, guest.position.resigned)
        }
    }

    @Test fun delayedLockCannotRevealWhileGuestIsResigning() {
        for (game in listOf(BoardGame.DUEL, BoardGame.ICE)) {
            val start = BoardPosition.initial(game)
            val host = BoardTable(start, 1, true, matchId = "id")
            val guest = BoardTable(start, 2, false, matchId = "id")
            assertTrue(guest.play(2, if (game == BoardGame.ICE) 17 else 1))
            host.receiveGuest(guest.guestFrame(JSONObject().put("kind", "sync")))
            val resignation = guest.guestFrame(JSONObject().put("kind", "resign"))
            assertTrue(host.play(1, if (game == BoardGame.ICE) 24 else 0))
            assertTrue(guest.adopt(host.snapshot(JSONObject()), start))
            val ack = guest.guestFrame(JSONObject().put("status", "ok"))
            val retry = guest.guestFrame(JSONObject().put("kind", "sync"))
            for (frame in listOf(ack, retry, resignation)) {
                assertFalse(frame.has("choice") || frame.has("salt") || frame.has("lock"))
                host.receiveGuest(frame)
            }
            assertTrue(host.position.moves.isEmpty())
            assertEquals(2, host.position.resigned)
        }
    }

    @Test fun aRevealAlreadyInFlightCannotResignTheFollowingRound() {
        val start = BoardPosition.initial(BoardGame.DUEL)
        val host = BoardTable(start, 1, true, matchId = "id")
        val guest = BoardTable(start, 2, false, matchId = "id")
        assertTrue(host.play(1, 0))
        assertTrue(guest.adopt(host.snapshot(JSONObject()), start))
        assertTrue(guest.play(2, 1))
        val earlier = guest.guestFrame(JSONObject().put("kind", "sync"))
        val later = guest.guestFrame(JSONObject().put("kind", "resign"))
        host.receiveGuest(earlier)
        host.receiveGuest(later)
        assertTrue(guest.adopt(host.snapshot(JSONObject()), host.position))
        assertFalse(guest.resigning)
        assertNull(guest.position.winner)
        assertEquals(1, guest.position.revision)
        assertFalse(guest.adopt(host.snapshot(JSONObject()).put("resigned", 2), host.position.resign(2)!!))
        assertTrue(guest.canPlay(2, 4))
    }
}
