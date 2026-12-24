package org.boardgames.prototype

/** THROWN lands on the other player, MOOD is how the sender feels, WORDS is a speech bubble. */
internal enum class TalkKind { THROWN, MOOD, WORDS }

/** Everything two friends can say. Only the id travels, so a peer can never put its own text on this screen. */
internal enum class TalkLine(val wireId: String, val text: String, val kind: TalkKind) {
    TOMATO("tomato", "扔番茄", TalkKind.THROWN),
    EGG("egg", "扔鸡蛋", TalkKind.THROWN),
    BOMB("bomb", "扔炸弹", TalkKind.THROWN),
    SLIPPER("slipper", "扔拖鞋", TalkKind.THROWN),
    BUCKET("bucket", "泼水", TalkKind.THROWN),
    SNOW("snow", "扔雪球", TalkKind.THROWN),
    ROSE("rose", "送花", TalkKind.THROWN),
    CHEERS("cheers", "干杯", TalkKind.THROWN),
    LAUGH("laugh", "大笑", TalkKind.MOOD),
    CRY("cry", "大哭", TalkKind.MOOD),
    ANGRY("angry", "生气", TalkKind.MOOD),
    PRAISE("praise", "点赞", TalkKind.MOOD),
    HELLO("hello", "你好呀", TalkKind.WORDS),
    HURRY("hurry", "该你啦", TalkKind.WORDS),
    THINKING("thinking", "让我想想", TalkKind.WORDS),
    CLEVER("clever", "这招真妙", TalkKind.WORDS),
    MERCY("mercy", "手下留情", TalkKind.WORDS),
    OOPS("oops", "哎呀失误", TalkKind.WORDS),
    BRAVO("bravo", "打得漂亮", TalkKind.WORDS),
    AGAIN("again", "再来一局", TalkKind.WORDS);

    val drawn get() = kind != TalkKind.WORDS

    companion object {
        fun fromWire(id: String): TalkLine? = entries.firstOrNull { it.wireId == id }
    }
}

internal data class TalkBubble(val id: Int, val text: String, val fault: Boolean = false)
internal data class TalkShot(val id: Int, val line: TalkLine)

/** What the match page shows; [incoming] stays until the page has started to play it. */
internal data class TalkState(
    val enabled: Boolean = false,
    val mine: TalkBubble? = null,
    val theirs: TalkBubble? = null,
    val incoming: TalkShot? = null,
    val readyAt: Long = 0,
    val large: Boolean = true,
)

/** The lines of one online match. Nothing here is saved, replayed or part of the game's state. */
internal class QijianTalk {
    private var lastId = 0
    private var mine: TalkBubble? = null
    private var theirs: TalkBubble? = null
    private var incoming: TalkShot? = null
    private var readyAt = 0L
    private var mineSince = 0L
    private var theirsSince = 0L
    private var unanswered = 0

    fun state(enabled: Boolean, large: Boolean) = TalkState(enabled, mine, theirs, incoming, readyAt, large)

    /** Returns a ticket for the reply, or null while drawn lines are still cooling down. */
    fun say(line: TalkLine, now: Long): Int? {
        if (line.drawn) {
            if (now < readyAt) return null
            readyAt = now + COOLDOWN
            mine = null
            lastId++
        } else showMine(line.text, fault = false)
        unanswered = lastId
        return unanswered
    }

    fun delivered(ticket: Int) {
        if (ticket == unanswered) unanswered = 0
    }

    /** A late failure never replaces something said after it. */
    fun failed(ticket: Int, reason: String) {
        if (ticket != unanswered) return
        unanswered = 0
        showMine(reason, fault = true)
    }

    /** The transport went away with a line still on its way, so no reply will come. */
    fun interrupted(reason: String) {
        if (unanswered != 0) failed(unanswered, reason)
    }

    fun hear(line: TalkLine) {
        if (line.drawn) incoming = TalkShot(++lastId, line)
        else {
            theirs = TalkBubble(++lastId, line.text)
            theirsSince = 0
        }
    }

    fun played(id: Int) {
        if (incoming?.id == id) incoming = null
    }

    /** Bubbles only age while the match page is in front, so one sent meanwhile is still there on return. */
    fun tick(now: Long, visible: Boolean) {
        if (!visible) return
        if (mine != null) if (mineSince == 0L) mineSince = now else if (now - mineSince >= BUBBLE) mine = null
        if (theirs != null) if (theirsSince == 0L) theirsSince = now else if (now - theirsSince >= BUBBLE) theirs = null
    }

    fun clear() {
        mine = null
        theirs = null
        incoming = null
        unanswered = 0
    }

    private fun showMine(text: String, fault: Boolean) {
        mine = TalkBubble(++lastId, text, fault)
        mineSince = 0
    }

    companion object {
        const val COOLDOWN = 3_000L
        const val BUBBLE = 4_000L
    }
}
