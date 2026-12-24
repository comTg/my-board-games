package org.boardgames.prototype

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Opaque unless [alpha] says otherwise; cells replace each other, they never blend. */
internal fun ink(rgb: Int, alpha: Int = 255) = (alpha shl 24) or rgb

internal fun clamp(v: Float, a: Float = 0f, b: Float = 1f) = max(a, min(b, v))
internal fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
/** Rounds halves up and, unlike roundToInt, treats NaN as 0. */
internal fun cell(v: Float) = floor(v + .5f).toInt()

/**
 * The coarse screen every reaction is drawn on. One cell is about 3dp, and the page scales it up without smoothing,
 * so the shapes stay in the app's pixel style on every density.
 */
internal class TalkPixels(val w: Int, val h: Int) {
    val buf = IntArray(w * h)

    fun clear() = buf.fill(0)

    fun set(x: Float, y: Float, c: Int) = put(cell(x), cell(y), c)
    private fun put(x: Int, y: Int, c: Int) {
        if (x in 0 until w && y in 0 until h) buf[y * w + x] = c
    }

    /** Both ends included. */
    fun row(x0: Int, x1: Int, y: Int, c: Int) {
        if (y < 0 || y >= h) return
        val a = max(0, x0)
        val b = min(w - 1, x1)
        if (b >= a) buf.fill(c, y * w + a, y * w + b + 1)
    }

    fun rect(x: Float, y: Float, width: Float, height: Float, c: Int) {
        val left = cell(x)
        val top = cell(y)
        for (j in 0 until cell(height)) row(left, left + cell(width) - 1, top + j, c)
    }

    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, c: Int) {
        if (rx <= 0 || ry <= 0) return
        for (y in max(0, ceil(cy - ry).toInt())..min(h - 1, floor(cy + ry).toInt())) {
            val d = (y - cy) / ry
            val half = rx * sqrt(max(0f, 1 - d * d))
            row(cell(cx - half), cell(cx + half), y, c)
        }
    }

    fun disc(cx: Float, cy: Float, r: Float, c: Int) = oval(cx, cy, r, r, c)

    /** Any convex polygon, as x, y pairs. */
    fun poly(c: Int, vararg p: Float) {
        var top = Float.POSITIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (i in 1 until p.size step 2) { top = min(top, p[i]); bottom = max(bottom, p[i]) }
        for (y in max(0, ceil(top).toInt())..min(h - 1, floor(bottom).toInt())) {
            var a = Float.POSITIVE_INFINITY
            var b = Float.NEGATIVE_INFINITY
            for (i in p.indices step 2) {
                val j = (i + 2) % p.size
                val y0 = p[i + 1]
                val y1 = p[j + 1]
                val at = y.toFloat()
                if ((y0 <= at) == (y1 <= at) && y0 != at && y1 != at) continue
                val x = if (y0 == y1) p[i] else mix(p[i], p[j], clamp((at - y0) / (y1 - y0)))
                a = min(a, x)
                b = max(b, x)
            }
            if (b >= a) row(cell(a), cell(b), y, c)
        }
    }

    /** [r] below 0.8 draws a line one cell wide. */
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, c: Int) {
        val n = max(1, ceil(hypot(x1 - x0, y1 - y0)).toInt())
        for (i in 0..n) {
            val k = i.toFloat() / n
            if (r < .8f) set(mix(x0, x1, k), mix(y0, y1, k), c) else disc(mix(x0, x1, k), mix(y0, y1, k), r, c)
        }
    }

    fun sprite(line: TalkLine, cx: Float, cy: Float, scale: Float = 1f, turn: Float = 0f) {
        val art = TalkSprites.of(line)
        val half = 8 * scale
        val cos = cos(turn)
        val sin = sin(turn)
        val reach = ceil(half * 1.42f).toInt()
        val x = cell(cx)
        val y = cell(cy)
        for (dy in -reach until reach) for (dx in -reach until reach) {
            val u = floor(((dx + .5f) * cos + (dy + .5f) * sin + half) / scale).toInt()
            val v = floor((-(dx + .5f) * sin + (dy + .5f) * cos + half) / scale).toInt()
            if (u < 0 || v < 0 || u > 15 || v > 15) continue
            val c = art[v * 16 + u]
            if (c != 0) put(x + dx, y + dy, c)
        }
    }

    /** The character 哈, outlined. */
    fun ha(cx: Float, cy: Float, scale: Float, turn: Float) {
        val cos = cos(turn)
        val sin = sin(turn)
        val reach = ceil((6 * scale + 2) * 1.42f).toInt()
        val x = cell(cx)
        val y = cell(cy)
        fun inked(u: Float, v: Float) = TalkSprites.ha(floor(u / scale + 6).toInt(), floor(v / scale + 6).toInt())
        for (dy in -reach..reach) for (dx in -reach..reach) {
            val u = dx * cos + dy * sin
            val v = -dx * sin + dy * cos
            if (abs(u) > 7 * scale + 2 || abs(v) > 6 * scale + 3) continue
            if (inked(u, v)) put(x + dx, y + dy, ink(0xfff0ba))
            else if (inked(u - 1, v - 1) || inked(u + 1, v) || inked(u - 1, v) || inked(u, v + 1) || inked(u, v - 2)) {
                put(x + dx, y + dy, ink(0x9a4a1e))
            }
        }
    }

    /** Removes cells in an ordered pattern; fading would leave the pixel style. */
    fun dissolve(k: Float) {
        if (k <= 0) return
        for (y in 0 until h) for (x in 0 until w) if (shade(x, y) < k) buf[y * w + x] = 0
    }

    companion object {
        private val BAYER = FloatArray(64).also { out ->
            // Each bit pair of (x xor y, y), lowest first, is one level of the 8 by 8 ordered pattern.
            for (y in 0 until 8) for (x in 0 until 8) {
                var v = 0
                for (bit in 0 until 3) v = v * 4 + 2 * ((x xor y) shr bit and 1) + (y shr bit and 1)
                out[y * 8 + x] = (v + .5f) / 64
            }
        }

        /** Threshold of a cell in the ordered pattern, between 0 and 1. */
        fun shade(x: Int, y: Int) = BAYER[(y and 7) * 8 + (x and 7)]
    }
}

/** 16 by 16 icons for the tray; the same art flies across the screen when a line is thrown. */
internal object TalkSprites {
    fun of(line: TalkLine): IntArray = art.getValue(line)
    fun ha(x: Int, y: Int) = y in HA.indices && x in HA[y].indices && HA[y][x] == '#'

    private val HA = """
        .......##....
        ......#..#...
        ####..#..#...
        #..#.#....#..
        #..##..##..#.
        #..#.........
        #..#.######..
        #..#.#....#..
        ####.#....#..
        .....#....#..
        .....######..
        .............
    """.trimIndent().lines()

    private val colors = mapOf(
        'k' to 0x2a1c33, 'K' to 0xb08a6b, 'w' to 0xffffff, 'W' to 0xe9ecf6, 'r' to 0xe23b34, 'R' to 0xb0222f,
        'o' to 0xff8a6b, 'g' to 0x58b368, 'G' to 0x2f7d4f, 'e' to 0xfff1d8, 'E' to 0xe6c79c, 'h' to 0xffffff,
        'b' to 0x4a5486, 'B' to 0x7f8bc0, 'l' to 0xa9b5e6, 'y' to 0xffd25d, 'Y' to 0xe89f35, 'L' to 0xffeeb0,
        'p' to 0xff8fab, 'P' to 0xd9517a, 'q' to 0xffc4d3, 'c' to 0x62bdf5, 'C' to 0xbfe6ff, 'm' to 0x8a2f43,
        'a' to 0xf2683f, 'A' to 0xc23f2c, 'n' to 0x5a6bb8, 'N' to 0x3f4c8c, 's' to 0xcfe4fa, 'S' to 0x8fb8e4,
    )

    private fun draw(rows: String) = rows.trimIndent().lines().let { lines ->
        IntArray(256) { i -> lines[i / 16][i % 16].let { if (it == '.') 0 else ink(colors.getValue(it)) } }
    }

    private val art = mapOf(
        TalkLine.TOMATO to draw("""
            ................
            ......G..G......
            ...G..gGgG.gG...
            ....gggGggg.....
            ..rrrgggggrrrr..
            .rroorgGgrrrrrr.
            .roohorrgrrrrrR.
            rroooorrrrrrrrRR
            rrooorrrrrrrrrRR
            rrrrrrrrrrrrrrRR
            rrrrrrrrrrrrrrRR
            rrrrrrrrrrrrrRRR
            .rrrrrrrrrrrRRR.
            .RrrrrrrrrrRRRR.
            ..RRRrrrRRRRRR..
            ....RRRRRRRR....
        """),
        TalkLine.EGG to draw("""
            .......ee.......
            .....eeeeee.....
            ....eehheeee....
            ....ehheeeee....
            ...eehheeeeeE...
            ...ehheeeeeeE...
            ..eehheeeeeeEE..
            ..eeeeeeeeeeEE..
            ..eeeeeeeeeeEE..
            ..eeeeeeeeeeEE..
            ..eeeeeeeeeEEE..
            ..eeeeeeeeeEEE..
            ...eeeeeeeEEE...
            ...EeeeeeEEEE...
            ....EEEEEEEE....
            ......EEEE......
        """),
        TalkLine.BOMB to draw("""
            ...........y.y..
            ..........y.a...
            .........K.ayy..
            ........K...y...
            .......K........
            .....BBBB.......
            ...BBbbbbBB.....
            ..BbbbbbbbbB....
            ..BblwbbbbbbB...
            .BbblwlbbbbbB...
            .BbbllbbbbbbB...
            .BbbbbbbbbbBB...
            .BbbbbbbbbbBB...
            ..BbbbbbbbBB....
            ...BBbbbbBBB....
            .....BBBBB......
        """),
        TalkLine.ROSE to draw("""
            ................
            .....PPPP.......
            ...PPppppPP.....
            ..PppPPPPppP....
            ..PpPqqqpPpP....
            ..PpPqPpqPpP....
            ..PppPPqpPpP....
            ..PPppqqppPP....
            ...PPPppPPP.....
            .....PPPP.......
            ......GG........
            ..gg..GG..gg....
            ..gggGGGGggg....
            ...ggGGGGgg.....
            ......GG........
            ......GG........
        """),
        TalkLine.SLIPPER to draw("""
            .....NNNNNN.....
            ....NccccccN....
            ...NcCCcccccN...
            ...NcCccPcccN...
            ...NcccPPPccN...
            ...NccPPpPPcN...
            ...NcPPcccPPN...
            ...PPpccccpPP...
            ...PPccccccPP...
            ....NccccccN....
            ....NccccccN....
            ....NccccccN....
            ...NccccccccN...
            ...NccccccccN...
            ....NccccccN....
            .....NNNNNN.....
        """),
        TalkLine.BUCKET to draw("""
            ................
            ....KKKKKKKK....
            ...K........K...
            ..K..........K..
            ..lCCCCCCCCCCl..
            ..lCcccccccCcl..
            ..nllllllllllN..
            ...nllnnnnnnN...
            ...nllnnnnnnN...
            ...nyyyyyyyyN...
            ...nllnnnnnnN...
            ....nlnnnnnN....
            ....nlnnnnnN....
            ....nyyyyyyN....
            ....NNNNNNNN....
            ................
        """),
        TalkLine.SNOW to draw("""
            ................
            ......SSSS......
            ....SSwwwwSS....
            ...SwwwwwwwwS...
            ..SwwwwwwwwwsS..
            ..SwwwwwwwwwsS..
            .SwwwwwwswwwssS.
            .SwwwwwwwwwwssS.
            .SwwswwwwwwsssS.
            .SwwwwwwwwwsssS.
            ..SwwwwwswsssS..
            ..SwwwwwwssssS..
            ...SswwsssssS...
            ....SSssssSS....
            ......SSSS......
            ................
        """),
        TalkLine.CHEERS to draw("""
            ................
            ...ww.www.ww....
            ..wwwwwwwwwww...
            ..wWwwwWwwwww...
            ..SwwWwwwwWwS...
            ..SyywyyywyySSS.
            ..SyLyyyyyyyS..S
            ..SyLyyYyyYyS..S
            ..SyLyyYyyYyS..S
            ..SyLyyYyyYyS..S
            ..SyLyyYyyYyS..S
            ..SyLyyyyyyySSS.
            ..SyyyyyyyyyS...
            ..SYYYYYYYYYS...
            ..SSSSSSSSSSS...
            ................
        """),
        TalkLine.LAUGH to draw("""
            .....YYYYYY.....
            ...YYyyyyyyYY...
            ..YyLLyyyyyyyY..
            .YyLyyyyyyyyyyY.
            .YyykkyyyykkyyY.
            YyykyykyykyykyyY
            YcyyyyyyyyyyyycY
            CcyykkkkkkkkyycC
            CcyykwwwwwwkyycC
            YyyykmmmmmmkyyyY
            YyyykmmppmmkyyyY
            .YyyykmppmkyyyY.
            .YyyyykkkkyyyyY.
            ..YyyyyyyyyyyY..
            ...YYyyyyyyYY...
            .....YYYYYY.....
        """),
        TalkLine.CRY to draw("""
            .....YYYYYY.....
            ...YYyyyyyyYY...
            ..YyLLyyyyyyyY..
            .YyLyykyykyyyyY.
            .YyykkyyyykkyyY.
            YyyyyyyyyyyyyyyY
            YykkkkyyyykkkkyY
            YyyccyyyyyyccyyY
            YyyccyyyyyyccyyY
            YyycCykkkkycCyyY
            YyycCkmmmmkcCyyY
            .YycckmppmkccyY.
            .YycCykkkkycCyY.
            ..Yccyyyyyyccy..
            ..cccYyyyyyYccc.
            .cCcc.YYYYYccCcc
        """),
        TalkLine.PRAISE to draw("""
            .......kk.......
            ......kyyk......
            ......kyLk......
            .....kyyLk......
            .....kyyyk......
            ....kyyyykkkkk..
            .kkkkyyyyyyyyyk.
            .knnkyyyyyyyyyk.
            .knnkyyyyykkkkk.
            .knnkyyyyyyyyyk.
            .knnkyyyyykkkk..
            .kNnkyyyyyyyyk..
            .kNnkYyyyykkk...
            .kNNkYYyyyyyk...
            .kkkkkYYYYYk....
            ......kkkkk.....
        """),
        TalkLine.ANGRY to draw("""
            .....a..aa..a...
            ..a..aa.aaa.aa..
            ..aaAaaaaaaaAa..
            ..AaaaaaaaaaaaA.
            .AaaaaaaaaaaaaA.
            .AkkaaaaaaaakkA.
            AaakkkaaaakkkaaA
            AaaawkkaakkwaaaA
            AaaawkkaakkwaaaA
            AaaaaaaaaaaaaaaA
            AaaaakkkkkkaaaaA
            .AaakwkwkwkkaaA.
            .AaakkwkwkwkaaA.
            ..AaakkkkkkaaA..
            ...AAaaaaaaAA...
            .....AAAAAA.....
        """),
    )
}
