package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QijianTalkTest {
    private val talk = QijianTalk()
    private val state get() = talk.state(enabled = true, large = true)

    @Test
    fun everyLineSurvivesTheWireAndUnknownOnesAreRejected() {
        for (line in TalkLine.entries) assertEquals(line, TalkLine.fromWire(line.wireId))
        assertEquals(TalkLine.entries.size, TalkLine.entries.map { it.wireId }.toSet().size)
        for (id in listOf("", "扔番茄", "TOMATO", "<b>hi</b>")) assertNull(TalkLine.fromWire(id))
    }

    @Test
    fun wordsShowAtOnceAndLeaveAfterFourSecondsOnThePage() {
        talk.say(TalkLine.HURRY, 1_000)
        assertEquals("该你啦", state.mine?.text)
        talk.tick(1_000, visible = true)
        talk.tick(4_900, visible = true)
        assertNotNull(state.mine)
        talk.tick(5_000, visible = true)
        assertNull(state.mine)
    }

    @Test
    fun whatArrivesWhileThePageIsHiddenWaitsForIt() {
        talk.hear(TalkLine.HELLO)
        talk.hear(TalkLine.EGG)
        talk.tick(1_000, visible = false)
        talk.tick(60_000, visible = false)
        assertEquals("你好呀", state.theirs?.text)
        assertEquals(TalkLine.EGG, state.incoming?.line)
        talk.tick(61_000, visible = true)
        assertNotNull(state.theirs)
        talk.tick(65_000, visible = true)
        assertNull(state.theirs)
    }

    @Test
    fun aThrowPlaysOnceAndTheSameOneAgainIsANewThrow() {
        talk.hear(TalkLine.TOMATO)
        val first = checkNotNull(state.incoming)
        talk.hear(TalkLine.TOMATO)
        val second = checkNotNull(state.incoming)
        assertNotEquals(first.id, second.id)
        talk.played(first.id)
        assertEquals(second, state.incoming)
        talk.played(second.id)
        assertNull(state.incoming)
    }

    @Test
    fun throwsCoolDownButWordsDoNot() {
        assertNotNull(talk.say(TalkLine.BOMB, 10_000))
        assertNull(talk.say(TalkLine.EGG, 12_999))
        assertNotNull(talk.say(TalkLine.MERCY, 12_999))
        assertNotNull(talk.say(TalkLine.OOPS, 12_999))
        assertNotNull(talk.say(TalkLine.EGG, 13_000))
        assertEquals(16_000, state.readyAt)
    }

    @Test
    fun aFailureReplacesOnlyTheLineItBelongsTo() {
        val old = checkNotNull(talk.say(TalkLine.HELLO, 0))
        val latest = checkNotNull(talk.say(TalkLine.HURRY, 100))
        talk.failed(old, "没发出去")
        assertEquals("该你啦", state.mine?.text)
        talk.failed(latest, "没发出去")
        assertEquals("没发出去", state.mine?.text)
        assertTrue(checkNotNull(state.mine).fault)
    }

    @Test
    fun aThrowThatFailsSaysSoEvenThoughItHadNoBubble() {
        val ticket = checkNotNull(talk.say(TalkLine.BUCKET, 0))
        assertNull(state.mine)
        talk.failed(ticket, "好友已离开")
        assertTrue(checkNotNull(state.mine).fault)
    }

    @Test
    fun losingTheTransportFailsOnlyWhatIsStillOnItsWay() {
        talk.delivered(checkNotNull(talk.say(TalkLine.HELLO, 0)))
        talk.interrupted("没发出去")
        assertFalse(checkNotNull(state.mine).fault)
        talk.say(TalkLine.HURRY, 0)
        talk.interrupted("没发出去")
        assertTrue(checkNotNull(state.mine).fault)
    }

    @Test
    fun aNewMatchStartsSilentAndIgnoresLateReplies() {
        val ticket = checkNotNull(talk.say(TalkLine.AGAIN, 0))
        talk.hear(TalkLine.CHEERS)
        talk.hear(TalkLine.BRAVO)
        talk.clear()
        talk.failed(ticket, "没发出去")
        assertNull(state.mine)
        assertNull(state.theirs)
        assertNull(state.incoming)
    }
}
