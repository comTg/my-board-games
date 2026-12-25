package org.boardgames.prototype

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QijianTalkEffectsTest {
    private val drawn = TalkLine.entries.filter { it.drawn }

    private fun effect(line: TalkLine, w: Int, h: Int, large: Boolean, seed: Int = 7) =
        TalkEffect.of(line, w, h, TalkPoint(w * .5f, h * .85f), TalkPoint(w * .75f, h * .14f), large, seed)

    /** Largest covered share of the screen over the whole run, and what is left on the last frame. */
    private fun run(effect: TalkEffect, px: TalkPixels): Pair<Float, Float> {
        var most = 0f
        var last = 0f
        for (frame in 0..(effect.length * 30).toInt()) {
            px.clear()
            effect.draw(px, (frame / 30f).coerceAtMost(effect.length - .001f))
            last = px.buf.count { it != 0 } / px.buf.size.toFloat()
            most = maxOf(most, last)
            val shake = effect.shake(frame / 30f)
            assertTrue(shake.getDistance() <= 20)
        }
        return most to last
    }

    @Test
    fun everyLineDrawsAndClearsOnPhonesTabletsAndSideways() {
        for ((w, h) in listOf(137 to 297, 120 to 214, 107 to 190, 143 to 229, 297 to 137, 229 to 143)) for (line in drawn) for (large in listOf(true, false)) {
            val (most, last) = run(effect(line, w, h, large), TalkPixels(w, h))
            val name = "${line.name} large=$large ${w}x$h"
            assertTrue("$name drew nothing", most > 0)
            assertTrue("$name left ${last * 100}% behind", last < .04f)
        }
    }

    @Test
    fun whatHitsTheGlassCoversMuchOfTheBoardAndTheSmallOneLeavesItAlone() {
        for (line in listOf(TalkLine.TOMATO, TalkLine.EGG, TalkLine.BOMB, TalkLine.SLIPPER, TalkLine.BUCKET, TalkLine.SNOW, TalkLine.CRY)) {
            assertTrue("${line.name} is too small", run(effect(line, 137, 297, large = true), TalkPixels(137, 297)).first > .35f)
        }
        for (line in drawn) {
            assertTrue("${line.name} hides the sender's board", run(effect(line, 137, 297, large = false), TalkPixels(137, 297)).first < .03f)
        }
    }

    @Test
    fun theStillFrameShowsTheLandedPicture() {
        for (line in drawn) for (large in listOf(true, false)) {
            val effect = effect(line, 137, 297, large)
            assertTrue("${line.name} still", effect.still >= effect.hit && effect.still < effect.length)
            val px = TalkPixels(137, 297)
            effect.draw(px, effect.still)
            assertTrue("${line.name} large=$large", px.buf.count { it != 0 } > if (large) 137 * 297 / 8 else 60)
        }
    }

    @Test
    fun aSeedAlwaysGivesTheSamePicture() {
        for (line in drawn) {
            val (a, b) = List(2) {
                TalkPixels(137, 297).also { px -> effect(line, 137, 297, large = true, seed = 3).draw(px, 1.2f) }.buf
            }
            assertArrayEquals(line.name, a, b)
        }
    }

    @Test
    fun drawingOffTheEdgesIsClipped() {
        val px = TalkPixels(10, 10)
        px.disc(-3f, -3f, 5f, 1)
        px.rect(8f, 8f, 9f, 9f, 2)
        px.line(-20f, 5f, 30f, 5f, 0f, 3)
        px.poly(4, -5f, 9f, 4f, 20f, -5f, 20f)
        px.sprite(TalkLine.EGG, 0f, 12f, 3f, 1f)
        px.ha(9f, 0f, 2f, .3f)
        px.oval(Float.NaN, 5f, 2f, 2f, 5)
        assertEquals(100, px.buf.size)
    }

    @Test
    fun dissolvingRemovesEverythingInTheEnd() {
        val px = TalkPixels(16, 16)
        px.buf.fill(1)
        px.dissolve(.5f)
        assertEquals(128, px.buf.count { it != 0 })
        px.dissolve(1f)
        assertEquals(0, px.buf.count { it != 0 })
    }
}
