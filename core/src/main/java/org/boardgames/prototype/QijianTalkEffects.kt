package org.boardgames.prototype

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU = (PI * 2).toFloat()
/** When a thrown thing reaches the glass. */
private const val HIT = .45f

private fun out(k: Float) = 1 - (1 - clamp(k)).let { it * it * it }
private fun inOut(k: Float) = clamp(k).let { it * it * (3 - 2 * it) }
/** Overshoots a little before settling on 1. */
private fun back(k: Float) = (clamp(k) - 1).let { 1 + 2.7f * it * it * it + 1.7f * it * it }
private fun wrap(v: Float, size: Float) = ((v % size) + size) % size

internal class TalkRandom(private var seed: Int) {
    fun next(): Float {
        seed = (seed * 1103515245 + 12345) and 0x7fffffff
        return (seed shr 8) / 8388607f
    }
}

internal class TalkPoint(val x: Float, val y: Float)

/**
 * One reaction. Times are seconds since it was sent: [hit] is when it lands, and [still] is the single frame shown
 * when the system's animations are off. Effects are not reusable, and time must not run backwards.
 */
internal abstract class TalkEffect(val length: Float, val hit: Float, val still: Float = hit + .7f) {
    abstract fun draw(px: TalkPixels, t: Float)

    /** How far the page underneath is knocked, in dp. */
    open fun shake(t: Float): Offset = Offset.Zero

    companion object {
        /**
         * [from] and [to] are in cells. A small effect plays over a seat; a large one picks its own spot in the middle
         * of the screen and ignores [to].
         */
        fun of(line: TalkLine, w: Int, h: Int, from: TalkPoint, to: TalkPoint, large: Boolean, seed: Int): TalkEffect {
            val rnd = TalkRandom(seed + 1)
            rnd.next()
            // Portrait phones are 120 to 140 cells wide; anything flatter is measured by its height instead.
            val unit = min(w.toFloat(), h * .62f)
            fun aim(y: Float) = if (large) TalkPoint(w / 2f, h * y) else to
            fun radius(reach: Float) = if (large) unit * reach else 9f
            return when (line) {
                TalkLine.TOMATO -> Tomato(from, aim(.42f), radius(.42f), large, rnd)
                TalkLine.EGG -> Egg(from, aim(.42f), radius(.46f), large, rnd)
                TalkLine.BOMB -> Bomb(from, aim(.42f), radius(.42f), unit, large, rnd)
                TalkLine.SLIPPER -> if (large) Slipper(from, w, h, unit, rnd) else SmallSlipper(from, to)
                TalkLine.BUCKET -> if (large) Bucket(from, w, h, rnd) else SmallBucket(from, to, rnd)
                TalkLine.SNOW -> Snow(from, aim(.42f), radius(.42f), w, h, unit, large, rnd)
                TalkLine.ROSE -> Rose(from, aim(.42f), radius(.42f), w, h, large, rnd)
                TalkLine.CHEERS -> if (large) Cheers(aim(.45f), w, h, unit, rnd) else Gift(line, from, to)
                TalkLine.LAUGH -> if (large) Laugh(from, aim(.42f), w, h, unit, rnd) else Pop(line, to)
                TalkLine.CRY -> if (large) Cry(from, aim(.33f), w, h, unit, rnd) else Pop(line, to)
                TalkLine.ANGRY -> if (large) Angry(from, aim(.4f), w, h, unit, rnd) else Pop(line, to)
                TalkLine.PRAISE -> if (large) Praise(aim(.42f), unit, rnd) else Pop(line, to)
                else -> error("${line.name} is only text")
            }
        }
    }
}

/** Decaying jolt of the page. */
private fun jolt(k: Float, length: Float, force: Float): Offset {
    if (k < 0 || k > length) return Offset.Zero
    val left = (1 - k / length) * force
    return Offset(sin(k * 74) * left, cos(k * 91) * left)
}

/** A thrown thing before it lands: it swells and spins toward the glass. */
private fun flight(px: TalkPixels, line: TalkLine, from: TalkPoint, to: TalkPoint, k: Float, size: Float) {
    val e = clamp(k).pow(1.6f)
    val arc = sin(clamp(k) * PI.toFloat()) * -16 * (if (size > 1) 1f else .8f)
    px.sprite(line, mix(from.x, to.x, e), mix(from.y, to.y, e) + arc, mix(1f, size, clamp(k).pow(3)), k * TAU * .9f)
}

private class Blob(val x: Float, val y: Float, val r: Float)
private class Run(val x: Float, val y: Float, val w: Float, val len: Float, val wait: Float)
private class Layer(val c: Int, val grow: Float, val dx: Float, val dy: Float, val k: Float)
private class Chip(val vx: Float, val vy: Float, val r: Float, val spin: Float, val kind: Float)

private fun around(a: Float, d: Float, tall: Float, r: Float) = Blob(cos(a) * d, sin(a) * d * tall, r)

/** The pieces of one splat, relative to its centre. [far] is how far the fingers reach, in radii. */
private fun splash(rnd: TalkRandom, r: Float, fingers: Int, far: Float, tall: Float): List<Blob> = buildList {
    add(Blob(0f, 0f, r * .66f))
    for (i in 0 until 8) {
        val a = (i + rnd.next() * .6f) / 8 * TAU
        val d = r * (.5f + rnd.next() * .16f)
        add(around(a, d, tall, r * (.24f + rnd.next() * .15f)))
    }
    for (i in 0 until fingers) {
        val a = (i + rnd.next() * .9f) / fingers * TAU
        val len = r * (.95f + rnd.next().pow(1.7f) * far)
        val neck = .035f + rnd.next() * .04f
        val bulb = r * (.06f + rnd.next() * .09f)
        val steps = ceil((len - r * .6f) / 1.5f).toInt()
        for (k in 0..steps) {
            val f = k.toFloat() / steps
            add(around(a, mix(r * .6f, len, f), tall, r * (.21f * (1 - f).pow(2.6f) + neck)))
        }
        add(around(a, len, tall, bulb))
        if (rnd.next() > .35f) {
            val drop = len + bulb + r * (.1f + rnd.next() * .4f)
            val turn = a + (rnd.next() - .5f) * .25f
            add(around(turn, drop, tall, r * (.025f + rnd.next() * .055f)))
        }
    }
}

private fun drips(rnd: TalkRandom, r: Float, count: Int, tall: Float) = List(count) { i ->
    val x = mix(-.68f, .68f, (i + rnd.next() * .8f) / count)
    Run(x * r, r * tall * sqrt(.5f - x * x), max(.6f, r * (.028f + rnd.next() * .03f)), r * (.4f + rnd.next() * 1.05f), rnd.next() * .35f)
}

/** Draws one shape several times, each layer smaller and brighter, which shades it like clay. */
private fun goo(px: TalkPixels, x: Float, y: Float, blobs: List<Blob>, runs: List<Run>, t: Float, vararg layers: Layer) {
    val grow = back(t / .17f)
    val swell = mix(.5f, 1f, clamp(t / .12f))
    for (layer in layers) {
        for (b in blobs) {
            val r = b.r * layer.k * swell + layer.grow
            if (r > .35f) px.disc(x + b.x * grow + layer.dx * b.r, y + b.y * grow + layer.dy * b.r, r, layer.c)
        }
        for (d in runs) {
            val len = d.len * inOut((t - .12f - d.wait) / 1.5f)
            val r = d.w * layer.k + layer.grow
            if (len < .5f || r <= .35f) continue
            px.rect(x + d.x - r, y + d.y, r * 2 + 1, len, layer.c)
            px.disc(x + d.x, y + d.y + len, r + d.w * .5f, layer.c)
        }
    }
}

/** Bits thrown off by a hit, under gravity. */
private fun chips(rnd: TalkRandom, count: Int, speed: Float) = List(count) {
    val a = rnd.next() * TAU
    val v = speed * (.4f + rnd.next() * .75f)
    Chip(cos(a) * v, sin(a) * v - speed * .35f, .6f + rnd.next() * 1.6f, rnd.next() * TAU, rnd.next())
}

private fun spray(px: TalkPixels, at: TalkPoint, bits: List<Chip>, k: Float, vararg colors: Int) {
    if (k > .9f) return
    for (b in bits) {
        px.disc(at.x + b.vx * k, at.y + b.vy * k + 150 * k * k, b.r * (1 - k * .8f), ink(colors[(b.kind * colors.size).toInt() % colors.size]))
    }
}

/** Comic impact spikes around a hit. */
private fun spikes(px: TalkPixels, x: Float, y: Float, inner: Float, outer: Float, count: Int, turn: Float, color: Int) {
    val w = min(.2f, 3.4f / inner)
    for (i in 0 until count) {
        val a = i.toFloat() / count * TAU + turn
        val far = outer * (if (i % 2 == 1) 1f else .8f)
        px.poly(ink(color), x + cos(a - w) * inner, y + sin(a - w) * inner, x + cos(a + w) * inner, y + sin(a + w) * inner,
            x + cos(a) * far, y + sin(a) * far)
    }
}

private class Seed(val x: Float, val y: Float, val turn: Float, val slide: Float)
private class Pulp(val x: Float, val y: Float, val rx: Float, val ry: Float)

private class Tomato(val from: TalkPoint, val to: TalkPoint, val r: Float, val big: Boolean, rnd: TalkRandom) :
    TalkEffect(HIT + (if (big) 2.6f else 1.3f), HIT) {
    private val tall = if (big) 1.22f else 1f
    private val blobs = splash(rnd, r, if (big) 14 else 8, if (big) .85f else .6f, tall)
    private val runs = drips(rnd, r, if (big) 9 else 3, tall)
    private val bits = chips(rnd, if (big) 26 else 8, if (big) 120f else 50f)
    private val seeds = List(if (big) 24 else 0) {
        val a = rnd.next() * TAU
        val d = sqrt(rnd.next()) * r * .74f
        Seed(cos(a) * d, sin(a) * d * tall, rnd.next() * TAU, 3 + rnd.next() * 13)
    }
    private val pulp = List(if (big) 9 else 0) {
        val a = rnd.next() * TAU
        val d = sqrt(rnd.next()) * r * .62f
        Pulp(cos(a) * d, sin(a) * d * tall, 4 + rnd.next() * 5, 3 + rnd.next() * 3)
    }

    override fun shake(t: Float) = if (big) jolt(t - HIT, .24f, 4f) else Offset.Zero

    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, TalkLine.TOMATO, from, to, t / HIT, if (big) 6f else 1f)
        val x = to.x
        val y = to.y + (if (big) 7 else 1) * inOut((k - .4f) / 2)
        goo(px, x, y, blobs, runs, k,
            Layer(ink(0x7c1226), if (big) 1.4f else .6f, 0f, .02f, 1f),
            Layer(ink(0xc9252f), 0f, 0f, 0f, 1f),
            Layer(ink(0xe8413a), if (big) -1.2f else -.6f, -.05f, -.07f, .86f))
        if (big) inside(px, x, y, k)
        // Wet shine near the top left of the core.
        px.oval(x - r * .36f, y - r * .46f * tall, r * .15f, r * .06f, ink(0xffc2ac))
        px.oval(x - r * .14f, y - r * .55f * tall, r * .05f, r * .035f, ink(0xffc2ac))
        spray(px, to, bits, k, 0xe8413a, 0xf86a4e, 0xffe3a1)
        px.dissolve((t - length + .5f) / .5f)
    }

    private fun inside(px: TalkPixels, x: Float, y: Float, k: Float) {
        val show = clamp(k / .15f)
        for (p in pulp) {
            px.oval(x + p.x * show, y + p.y * show + 1, p.rx, p.ry, ink(0xb01f2c))
            px.oval(x + p.x * show, y + p.y * show, p.rx, p.ry, ink(0xf86a4e))
            px.oval(x + p.x * show - 1, y + p.y * show - 1, p.rx * .45f, p.ry * .4f, ink(0xff9b7c))
        }
        for (s in seeds) {
            val sx = x + s.x * show
            val sy = y + s.y * show + s.slide * inOut((k - .3f) / 1.8f)
            px.oval(sx, sy, 2.6f, 2f, ink(0xf4764f))
            px.line(sx, sy, sx + cos(s.turn) * 1.6f, sy + sin(s.turn) * 1.3f, 0f, ink(0xffe3a1))
        }
        // The stalk peels off and slides down on its own.
        val sx = x - r * .12f
        val sy = y - r * .3f + 26 * inOut((k - .35f) / 1.9f)
        for (pass in 0..1) for (i in 0 until 5) {
            val a = i / 5f * TAU + .4f
            val top = sy + 1 - pass
            px.line(sx, top, sx + cos(a) * 8 * show, top + sin(a) * 6 * show, if (pass == 0) 1.6f else 1.1f,
                ink(if (pass == 0) 0x1f5a38 else 0x58b368))
        }
        px.disc(sx, sy, 1.6f, ink(0xa8dc8c))
    }
}

private class Shell(val x: Float, val y: Float, val turn: Float, val r: Float, val slide: Float)

private class Egg(val from: TalkPoint, val to: TalkPoint, val r: Float, val big: Boolean, rnd: TalkRandom) :
    TalkEffect(HIT + (if (big) 2.8f else 1.3f), HIT) {
    private val tall = if (big) 1.2f else 1f
    private val blobs = splash(rnd, r, if (big) 11 else 6, if (big) .5f else .4f, tall)
    private val runs = drips(rnd, r, if (big) 8 else 3, tall)
    private val bits = chips(rnd, if (big) 16 else 5, if (big) 130f else 45f)
    private val stuck = List(if (big) 7 else 0) {
        val a = rnd.next() * TAU
        val d = r * (.35f + rnd.next() * .55f)
        Shell(cos(a) * d, sin(a) * d * tall, rnd.next() * TAU, 5 + rnd.next() * 5, 8 + rnd.next() * 22)
    }

    override fun shake(t: Float) = if (big) jolt(t - HIT, .2f, 3f) else Offset.Zero

    private fun shell(px: TalkPixels, x: Float, y: Float, size: Float, turn: Float) {
        for (pass in 0..1) {
            val dx = if (pass == 0) .6f else 0f
            val dy = if (pass == 0) 1.6f else 0f
            px.poly(ink(if (pass == 0) 0xb08a5f else 0xfff1d8), *FloatArray(8) {
                val a = turn + CORNERS[it / 2]
                if (it % 2 == 0) x + cos(a) * size + dx else y + sin(a) * size + dy
            })
        }
    }

    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, TalkLine.EGG, from, to, t / HIT, if (big) 6f else 1f)
        val x = to.x
        val y = to.y + (if (big) 8 else 1) * inOut((k - .3f) / 2)
        goo(px, x, y, blobs, runs, k,
            Layer(ink(0x9fadc9, 235), if (big) 1.3f else .6f, 0f, .02f, 1f),
            Layer(ink(0xdfe6f4, 238), 0f, 0f, 0f, 1f),
            Layer(ink(0xfbfcff, 242), if (big) -1.5f else -.6f, -.04f, -.06f, .87f))
        // The yolk lets go and slides, thinning into a trail behind it.
        val yolk = r * .31f * back(k / .2f)
        val run = if (big) r * 1.05f * inOut((k - .45f) / 1.9f) else r * .35f * inOut(k)
        val top = y - r * .12f
        val thin = if (run > 1) mix(1f, .32f, clamp(run / r)) else 1f
        for (pass in 0..2) for (i in 0..14) {
            val f = i / 14f
            val size = yolk * mix(thin, 1f, f * f)
            when (pass) {
                0 -> px.disc(x, top + run * f + 1, size + (if (big) 1.3f else .5f), ink(0xc9700f))
                1 -> px.disc(x, top + run * f, size, ink(0xffab1f))
                else -> px.disc(x - .12f * yolk, top + run * f - .14f * yolk, size * .74f, ink(0xffc83f))
            }
        }
        px.oval(x - yolk * .42f, top + run - yolk * .42f, yolk * .24f, yolk * .15f, ink(0xfff6cf))
        for (s in stuck) shell(px, x + s.x, y + s.y + s.slide * inOut((k - .35f) / 1.9f), s.r * back(k / .14f), s.turn)
        if (k < 1) for (b in bits) {
            shell(px, to.x + b.vx * k, to.y + b.vy * k + 190 * k * k, (if (big) 2.5f else 1f) + b.r * 1.6f, b.spin + k * 9)
        }
        px.dissolve((t - length + .5f) / .5f)
    }

    private companion object {
        val CORNERS = floatArrayOf(0f, .9f, 1.9f, 3.6f)
    }
}

private class Puff(val x: Float, val y: Float, val r: Float, val wait: Float, val life: Float, val rise: Float) {
    var age = 0f
}
private class Crack(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val at: Float)

private class Bomb(val from: TalkPoint, val to: TalkPoint, val r: Float, unit: Float, val big: Boolean, rnd: TalkRandom) :
    TalkEffect((if (big) 1.45f + 2.1f else .75f + .9f), if (big) 1.45f else .75f, if (big) 1.75f else .95f) {
    private val blow = hit
    private val body = if (big) unit * .208f else 5f
    private val puffs = List(if (big) 84 else 12) { i ->
        val a = rnd.next() * TAU
        val d = if (i < 8) rnd.next() * .3f else sqrt(rnd.next()) * 1.32f
        Puff(cos(a) * d * r, sin(a) * d * r * 1.4f, r * (.17f + rnd.next() * .25f), d * .11f + rnd.next() * .05f, .55f + rnd.next() * .45f, 6 + rnd.next() * 18)
    }
    private val bits = chips(rnd, if (big) 44 else 8, if (big) 210f else 60f)
    private val cracks = buildList {
        if (big) for (i in 0 until 11) {
            var a = (i + rnd.next() * .6f) / 11 * TAU
            var x = 0f
            var y = 0f
            for (k in 0 until 6) {
                val step = r * (.24f + rnd.next() * .2f)
                val nx = x + cos(a) * step
                val ny = y + sin(a) * step * 1.15f
                add(Crack(x, y, nx, ny, k / 6f))
                if (k > 0 && rnd.next() > .45f) {
                    val b = a + (if (rnd.next() > .5f) .8f else -.8f)
                    add(Crack(nx, ny, nx + cos(b) * step * .8f, ny + sin(b) * step * .8f, (k + 1) / 6f))
                }
                x = nx
                y = ny
                a += (rnd.next() - .5f) * .7f
            }
        }
    }

    override fun shake(t: Float) = when {
        !big -> Offset.Zero
        t < blow -> jolt(t - LAND, .16f, 3f)
        else -> jolt(t - blow, .6f, 13f)
    }

    override fun draw(px: TalkPixels, t: Float) {
        if (t < LAND) return flight(px, TalkLine.BOMB, from, to, t / LAND, if (big) 3f else 1f)
        val k = t - blow
        if (k < 0) return fuse(px, t)
        if (big) glass(px, k)
        if (k < .1f && big) px.buf.fill(ink(0xfffbe8, (235 * (1 - k / .16f)).toInt()))
        val live = puffs.onEach { it.age = (k - it.wait) / it.life }.filter { it.age >= 0 && it.age < 1.35f }.sortedByDescending { it.age }
        val spread = out(k / .3f)
        // Rims first, then every core on top, so the puffs boil together instead of reading as balls.
        for (pass in 0..3) for (p in live) {
            val stage = clamp(7.6f - p.age * 8.5f, 0f, 7f).toInt()
            if (pass == 3 && stage < 3) continue
            val size = p.r * back(p.age / .3f) * (if (p.age > .8f) 1 - (p.age - .8f) / .55f else 1f)
            val lift = size * LIFT[pass]
            px.disc(to.x + p.x * spread - lift * .6f, to.y + p.y * spread - p.rise * p.age - lift, size * SIZE[pass],
                ink(HEAT[(stage + pass - 1).coerceIn(0, 7)]))
        }
        if (big && k < .42f) {
            // Shock ring: runs past the edges of the screen.
            val reach = r * 2.9f * out(k / .42f)
            var w = 0
            while (w < 4 * (1 - k / .42f)) {
                for (i in 0 until 420) px.set(to.x + cos(i / 420f * TAU) * (reach - w), to.y + sin(i / 420f * TAU) * (reach - w), ink(0xffe9b0, 210))
                w++
            }
        }
        if (k < 1.1f) for (b in bits) {
            val x = to.x + b.vx * k
            val y = to.y + b.vy * k + 170 * k * k
            px.line(x, y, x - b.vx * .02f, y - (b.vy + 340 * k) * .02f, b.r * .5f * (1 - k * .6f), ink(SPARKS[(b.kind * 3).toInt() % 3]))
        }
        px.dissolve((t - length + .55f) / .55f)
    }

    /** The last beats before it goes: swelling, reddening, fuse burning down. */
    private fun fuse(px: TalkPixels, t: Float) {
        val wait = (t - LAND) / (blow - LAND)
        val beat = sin(wait.pow(1.5f) * TAU * 4)
        val hot = beat > .35f
        val r = body * (1 + .07f * beat * wait + .1f * wait) * back((t - LAND + .1f) / .24f)
        val x = to.x
        val y = to.y
        if (big && hot) for (ring in 0..1) for (i in 0 until 90) {
            px.set(x + cos(i / 90f * TAU) * (r + 7 + ring * 6), y + sin(i / 90f * TAU) * (r + 7 + ring * 6), ink(0xf2762b, if (ring == 1) 120 else 220))
        }
        val capX = x + r * .62f
        val capY = y - r * .78f
        val tipX = x + r * 1.15f - r * .42f * wait
        val tipY = y - r * 1.5f + r * .42f * wait
        px.line(capX, capY, tipX, tipY, if (big) 1.8f else .5f, ink(0x8a6b55))
        px.line(x + r * .5f, y - r * .6f, capX, capY, if (big) 6f else 1.2f, ink(0x4e587f))
        px.disc(x, y, r + (if (big) 1.6f else .6f), ink(if (hot) 0x7a1f27 else 0x10142a))
        px.disc(x, y, r, ink(if (hot) 0xc23a35 else 0x2b3150))
        px.disc(x - r * .12f, y - r * .14f, r * .8f, ink(if (hot) 0xe8584a else 0x3a4268))
        px.oval(x - r * .42f, y - r * .44f, r * .2f, r * .14f, ink(0xdfe5ff))
        if (big) px.oval(x - r * .6f, y - r * .12f, r * .06f, r * .1f, ink(0x9aa6d6))
        val flick = (t * 24).toInt()
        for (i in 0 until 8) {
            val a = i / 8f * TAU + flick
            val d = (if (big) 3.5f else 1.2f) * (1 + i % 2) + (1 + flick % 3) * .6f
            px.line(tipX, tipY, tipX + cos(a) * d, tipY + sin(a) * d, 0f, ink(if (i % 2 == 1) 0xffd25d else 0xff8a3d))
        }
        px.disc(tipX, tipY, if (big) 2f else .7f, ink(0xfffbe0))
    }

    /** Scorch and cracked glass stay behind once the smoke clears. */
    private fun glass(px: TalkPixels, k: Float) {
        val reach = r * 1.3f * out(k / .2f)
        for (y in max(0, floor(to.y - reach * 1.1f).toInt())..min(px.h - 1, floor(to.y + reach * 1.1f).toInt())) for (x in 0 until px.w) {
            val d = hypot(x - to.x, (y - to.y) / 1.1f) / reach
            if (TalkPixels.shade(x, y) > d * 1.05f) px.buf[y * px.w + x] = ink(if (d < .35f) 0x100e1b else 0x1d1828, 226)
        }
        val grown = out(k / .16f)
        for (shift in 1 downTo 0) for (c in cracks) if (c.at < grown) {
            px.line(to.x + c.x0 + shift, to.y + c.y0 + shift, to.x + c.x1 + shift, to.y + c.y1 + shift, if (c.at < .3f) .8f else 0f,
                if (shift == 1) ink(0x070912, 170) else ink(0xeaf2ff, 240))
        }
    }

    private companion object {
        const val LAND = .5f
        val HEAT = intArrayOf(0x2b2a3e, 0x47384c, 0x7d2f3a, 0xc9402c, 0xf2762b, 0xffb02e, 0xffe36b, 0xfffbe0)
        val SPARKS = intArrayOf(0xffe36b, 0xff8a3d, 0x4e587f)
        val SIZE = floatArrayOf(1.12f, 1f, .74f, .44f)
        val LIFT = floatArrayOf(0f, 0f, .16f, .2f)
    }
}

private class Petal(val x: Float, val y: Float, val vx: Float, val vy: Float, val fall: Float, val sway: Float, val phase: Float,
                    val size: Float, val tone: IntArray, val burst: Boolean)

private class Rose(val from: TalkPoint, val to: TalkPoint, r: Float, w: Int, h: Int, val big: Boolean, rnd: TalkRandom) :
    TalkEffect(HIT + (if (big) 3f else 1.4f), HIT) {
    private val petals = List(if (big) 96 else 9) { i ->
        val burst = i % 3 == 0
        val a = rnd.next() * TAU
        val v = r * (.5f + rnd.next() * 1.6f)
        Petal(if (burst) to.x else rnd.next() * w, if (burst) to.y else -10 - rnd.next() * h * .95f, if (burst) cos(a) * v else 0f, if (burst) sin(a) * v else 0f,
            (if (big) 1f else .25f) * (if (burst) 40 + rnd.next() * 40 else 95 + rnd.next() * 60), 3 + rnd.next() * 7, rnd.next() * TAU,
            if (big) 3.2f + rnd.next() * 3.6f else 1.4f, REDS[(rnd.next() * 3).toInt().coerceAtMost(2)], burst)
    }.filter { big || it.burst || it.phase > 2 }
    private val heads = if (big) BOUQUET else floatArrayOf(0f, 0f, 1f)

    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, TalkLine.ROSE, from, to, t / HIT, if (big) 3f else 1f)
        val gone = clamp((k - (if (big) 1.3f else .7f)) / .4f)
        if (gone < 1) {
            for (i in heads.indices step 3) {
                val x = heads[i]
                val open = back((k - abs(x) / 300) / .26f)
                if (open > 0) px.sprite(TalkLine.ROSE, to.x + x * open, to.y + heads[i + 1] * open + sin(k * 5 + x) * 1.2f,
                    max(.6f, heads[i + 2] * open), sin(k * 4 + x) * .05f + x * .008f)
            }
            px.dissolve(gone)
        }
        val drag = (1 - exp(-4 * k)) / 4 * 3.2f
        for (p in petals) {
            val x = p.x + p.vx * drag + sin(k * 3 + p.phase) * p.sway
            val y = p.y + p.vy * drag + p.fall * k * (if (p.burst) k else 1f)
            val flip = cos(k * 4.5f + p.phase)
            val wide = max(.8f, abs(flip) * p.size)
            px.oval(x, y + 1, wide, p.size * .72f, ink(p.tone[2]))
            px.oval(x, y, wide, p.size * .66f, ink(p.tone[if (flip > 0) 1 else 0]))
            if (wide > 1.8f) px.oval(x - wide * .3f, y - p.size * .2f, wide * .35f, p.size * .2f, ink(p.tone[0]))
        }
        px.dissolve((t - length + .5f) / .5f)
    }

    private companion object {
        val REDS = arrayOf(intArrayOf(0xffc4d3, 0xff8fab, 0xd9517a), intArrayOf(0xffa9bd, 0xf0567f, 0xb12f5c), intArrayOf(0xffe3ea, 0xffb3c7, 0xe27d9c))
        /** x, y and scale of each flower. */
        val BOUQUET = floatArrayOf(-34f, 10f, 2.5f, 34f, 10f, 2.5f, -18f, -18f, 2.5f, 19f, -19f, 2.5f, 0f, 8f, 4f)
    }
}

/** Half the width of a sole at each point from toe to heel, in sole lengths. */
private val SOLE = FloatArray(101) { i ->
    val v = i / 100f - .5f
    (0..24).maxOf { k ->
        val s = mix(-.315f, .36f, k / 24f)
        val r = if (s < .06f) mix(.185f, .128f, inOut((s + .24f) / .3f)) else mix(.128f, .14f, inOut((s - .06f) / .24f))
        sqrt(max(0f, r * r - (v - s) * (v - s)))
    }
}

/** Three slaps, each leaving its red print, before the slipper slides off the glass. */
private class Slipper(val from: TalkPoint, w: Int, h: Int, unit: Float, rnd: TalkRandom) :
    TalkEffect(HIT + 2 * BEAT + 1.9f, HIT, HIT + 2 * BEAT + .1f) {
    private class Slap(val x: Float, val y: Float, val turn: Float, val at: Float)
    private val size = unit * 1.18f
    private val slaps = List(3) { i ->
        Slap(w * floatArrayOf(.31f, .69f, .45f)[i], h * floatArrayOf(.36f, .47f, .62f)[i],
            floatArrayOf(-.4f, .36f, -.16f)[i] + (rnd.next() - .5f) * .12f, HIT + i * BEAT)
    }

    override fun shake(t: Float) = slaps.lastOrNull { t >= it.at }?.let { jolt(t - it.at, .22f, 8f) } ?: Offset.Zero

    /** Stamps a sole, either the shoe itself or the print it leaves. */
    private fun sole(px: TalkPixels, x: Float, y: Float, size: Float, turn: Float, print: Boolean) {
        val cos = cos(turn)
        val sin = sin(turn)
        val reach = ceil(size * .54f)
        for (j in max(0, cell(y - reach))..min(px.h - 1, cell(y + reach))) for (i in max(0, cell(x - reach))..min(px.w - 1, cell(x + reach))) {
            val u = (i - x) * cos + (j - y) * sin
            val v = -(i - x) * sin + (j - y) * cos
            val at = cell((v / size + .5f) * 100)
            if (at < 0 || at > 100) continue
            val edge = SOLE[at] * size - abs(u)
            if (edge < 0) continue
            val groove = edge > size * .035f && (v + abs((u + 400) % 12 - 6) * .8f + 400) % 9 < 3.4f
            if (print) {
                val solid = if (groove) .95f else if (edge < 3.5f) .9f else .5f
                if (TalkPixels.shade(i, j) < solid) px.buf[j * px.w + i] = ink(if (groove) 0xc22a3a else if (edge < 3.5f) 0xd93a45 else 0xf76d6d, 236)
            } else px.buf[j * px.w + i] = ink(if (edge < 1.8f) 0x1d2b5c else if (edge < 5) 0x3f6fd0 else if (groove) 0x2f5bb5 else 0x62a8f5)
        }
    }

    private fun shoe(px: TalkPixels, x: Float, y: Float, size: Float, turn: Float) {
        sole(px, x, y, size, turn, print = false)
        // The three plugs under a flip-flop, where its strap comes through.
        for (i in 0 until 3) {
            val u = floatArrayOf(.02f, -.1f, .1f)[i] * size
            val v = (if (i == 0) -.31f else -.05f) * size
            val cx = x + u * cos(turn) - v * sin(turn)
            val cy = y + u * sin(turn) + v * cos(turn)
            px.disc(cx, cy, size * .036f, ink(0x1d2b5c))
            px.disc(cx, cy, size * .027f, ink(0xff8fab))
            px.disc(cx - .7f, cy - .7f, size * .011f, ink(0xffdbe5))
        }
    }

    override fun draw(px: TalkPixels, t: Float) {
        if (t < HIT) return flight(px, TalkLine.SLIPPER, from, TalkPoint(slaps[0].x, slaps[0].y), t / HIT, 6.5f)
        for (s in slaps) if (t >= s.at) sole(px, s.x, s.y, size, s.turn, print = true)
        val n = slaps.indexOfLast { t >= it.at }
        val s = slaps[n]
        val k = t - s.at
        if (k < .16f) spikes(px, s.x, s.y, size * .3f, size * (.52f + k), 14, n.toFloat(), if (k < .08f) 0xffffff else 0xffd25d)
        if (n < 2) {
            // Lifts, swings across and comes down again on the next beat.
            val f = inOut((k - .1f) / (BEAT - .1f))
            val next = slaps[n + 1]
            shoe(px, mix(s.x, next.x, f), mix(s.y, next.y, f), size * (1 + .42f * sin(f * PI.toFloat())), mix(s.turn, next.turn, f))
        } else {
            val slide = max(0f, k - .4f)
            if (slide < 1) shoe(px, s.x + slide * 12, s.y + 22 * inOut(slide / .3f) + 420 * slide.pow(2.6f), size, s.turn - slide * .5f)
        }
        px.dissolve((t - length + .5f) / .5f)
    }

    private companion object {
        const val BEAT = .36f
    }
}

private class SmallSlipper(val from: TalkPoint, val to: TalkPoint) : TalkEffect(HIT + 1.2f, HIT) {
    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, TalkLine.SLIPPER, from, to, t / HIT, 1f)
        val slap = (k / .24f).toInt()
        val beat = k % .24f / .24f
        val fall = max(0f, k - .72f)
        if (fall == 0f && beat < .5f) spikes(px, to.x, to.y, 9f, 14f, 10, slap.toFloat(), 0xffd25d)
        px.sprite(TalkLine.SLIPPER, to.x + fall * 14, to.y + 260 * fall * fall, if (fall > 0) 1f else 1 + .5f * beat, (if (slap % 2 == 1) .4f else -.4f) + fall * 5)
        px.dissolve((t - length + .25f) / .25f)
    }
}

private class Bead(val x: Float, val y: Float, val r: Float, val wait: Float)
private class Foam(val x: Float, val wait: Float, val up: Float, val r: Float)

/** The bucket tips over the top of the screen; afterwards the glass stays beaded. */
private class Bucket(val from: TalkPoint, w: Int, h: Int, rnd: TalkRandom) : TalkEffect(3.5f, POUR + .1f, POUR + .5f) {
    private val at = TalkPoint(w * .5f, h * .15f)
    // Streams a few columns wide, each with its own shade and pace.
    private val lane = FloatArray(w)
    private val late = FloatArray(w)

    init {
        var x = 0
        while (x < w) {
            val wide = 2 + (rnd.next() * 5).toInt()
            val shade = rnd.next()
            val lag = rnd.next() * .07f
            for (i in 0 until wide) if (x < w) { lane[x] = shade; late[x] = lag; x++ }
        }
    }

    private val beads = List(58) { Bead(rnd.next() * w, h * (.1f + rnd.next() * .85f), 1.2f + rnd.next().let { it * it } * 4.6f, rnd.next() * .7f) }
    private val foam = List(30) { Foam(rnd.next() * w, .42f + rnd.next() * .5f, 10 + rnd.next() * 34, 1.5f + rnd.next() * 4) }

    override fun shake(t: Float) = if (t > POUR + .3f && t < POUR + 1) jolt(t - POUR - .3f, .7f, 4f) else Offset.Zero

    private fun fallen(q: Float) = 150 * q + 620 * q * q

    override fun draw(px: TalkPixels, t: Float) {
        if (t < HIT) return flight(px, TalkLine.BUCKET, from, at, t / HIT, SCALE)
        val k = t - POUR
        for (b in beads) {
            val q = k - .95f - b.wait * .3f
            if (q < 0) continue
            val run = if (b.r > 2.6f) (b.r - 2) * 9 * inOut((q - b.wait) / 1.4f) else 0f
            val r = b.r * back(q / .16f)
            val y = b.y + run
            if (run > 2) px.rect(b.x - .5f, b.y, 1.6f, run, ink(0xbfe6ff, 120))
            px.oval(b.x, y + .6f, r + .7f, r * 1.15f + .7f, ink(0x2f86cf, 200))
            px.oval(b.x, y, r, r * 1.1f, ink(0x8fd0fa, 205))
            if (r > 1.6f) px.oval(b.x - r * .3f, y - r * .4f, r * .32f, r * .26f, ink(0xffffff))
        }
        if (k > 0) for (x in 0 until px.w) pour(px, x, k)
        for (f in foam) {
            val q = (k - f.wait) / .6f
            if (q > 0 && q < 1) px.disc(f.x, px.h - sin(q * PI.toFloat()) * f.up, f.r * (1 - q * .6f), ink(if (q < .5f) 0xffffff else 0xbfe6ff))
        }
        val away = inOut((k - .85f) / .35f)
        if (away < 1) px.sprite(TalkLine.BUCKET, at.x + sin(t * 40) * (if (k > 0 && k < .7f) .8f else 0f), at.y - away * 90, SCALE, 2.75f * inOut((t - HIT) / .26f))
        px.dissolve((t - length + .5f) / .5f)
    }

    private fun pour(px: TalkPixels, x: Int, k: Float) {
        val side = abs(x - at.x) / (px.w / 2f)
        val q = k - side * .15f - late[x]
        if (q <= 0) return
        val top = at.y + 14 + side * side * 40
        val head = min(px.h.toFloat(), top + fallen(q))
        val ending = q > .72f
        val tail = if (ending) top + fallen(q - .72f) else top
        val shade = lane[x]
        val base = if (shade < .32f) 0x2f86cf else if (shade < .7f) 0x459fe6 else 0x62bdf5
        var y = max(0, cell(tail))
        while (y < head) {
            px.buf[y * px.w + x] = ink(when {
                head - y < 5 && head < px.h -> 0xffffff
                ending && y - tail < 4 -> 0xe3f5ff
                wrap(y - k * 520 + shade * 230, 84f) < 9 + shade * 20 -> 0xbfe6ff
                else -> base
            }, 236)
            y++
        }
    }

    private companion object {
        const val POUR = HIT + .2f
        const val SCALE = 4.4f
    }
}

private class Drop(val wait: Float, val x: Float, val vx: Float, val r: Float, val c: Int)

private class SmallBucket(val from: TalkPoint, to: TalkPoint, rnd: TalkRandom) : TalkEffect(1.9f, HIT) {
    private val at = TalkPoint(to.x - 5, to.y - 9)
    private val drops = List(26) { i -> Drop(.1f + i * .022f, 5 + rnd.next() * 9, (rnd.next() - .4f) * 16, .8f + rnd.next() * 1.4f, if (i % 3 != 0) 0x62bdf5 else 0xbfe6ff) }

    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, TalkLine.BUCKET, from, at, t / HIT, 1f)
        for (d in drops) {
            val q = k - d.wait
            if (q > 0 && q < .6f) px.disc(at.x + d.x + d.vx * q, at.y + 4 + 40 * q + 110 * q * q, d.r, ink(d.c))
        }
        px.sprite(TalkLine.BUCKET, at.x, at.y, 1f, 2.1f * inOut(k / .25f))
        px.dissolve((k - .95f) / .3f)
    }
}

private class Lump(val x: Float, val y: Float, val r: Float, val fall: Float)
private class Fern(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val start: Float, val stem: Boolean)
private class Flake(val x: Float, val y: Float, val v: Float, val sway: Float, val phase: Float, val star: Boolean)

/** Packed snow in the middle, then frost ferns closing in from the edges. */
private class Snow(val from: TalkPoint, val to: TalkPoint, r: Float, val w: Int, val h: Int, val unit: Float, val big: Boolean, rnd: TalkRandom) :
    TalkEffect(HIT + (if (big) 3f else 1.3f), HIT, if (big) HIT + 1.5f else HIT + .7f) {
    private val blobs = buildList {
        add(Blob(0f, 0f, r * .62f))
        for (i in 0 until 17) {
            val a = (i + rnd.next() * .7f) / 17 * TAU
            val d = r * (.55f + rnd.next() * .3f)
            add(around(a, d, 1.08f, r * (.13f + rnd.next() * .17f)))
            val far = r * (1.02f + rnd.next().let { it * it } * .75f)
            val b = a + rnd.next() * .3f
            add(around(b, far, 1.08f, r * (.03f + rnd.next() * .07f)))
        }
    }
    private val bits = chips(rnd, if (big) 60 else 10, if (big) 150f else 45f)
    private val lumps = List(if (big) 16 else 0) {
        val a = rnd.next() * TAU
        val d = sqrt(rnd.next()) * r * .55f
        Lump(cos(a) * d, sin(a) * d, 2.5f + rnd.next() * 5, rnd.next())
    }
    private val roughWidth = (w shr 2) + 1
    private val rough = FloatArray(if (big) roughWidth * ((h shr 2) + 1) else 0) { rnd.next() }
    private val ferns = buildList {
        if (big) for (i in 0 until 26) {
            val edge = i % 4
            val along = (i / 4 + rnd.next() * .8f) / 6.5f
            val x = when (edge) { 1 -> w.toFloat(); 3 -> 0f; else -> along * w }
            val y = when (edge) { 0 -> 0f; 2 -> h.toFloat(); else -> along * h }
            val a = atan2(h * .45f - y, w / 2f - x) + (rnd.next() - .5f) * .9f
            val len = 26 + rnd.next() * 32
            add(Fern(x, y, x + cos(a) * len, y + sin(a) * len, 0f, stem = true))
            var d = 5
            while (d < len - 3) {
                for (side in -1..1 step 2) {
                    val b = a + side * .95f
                    val twig = (len - d) * .32f + 1.5f
                    val bx = x + cos(a) * d
                    val by = y + sin(a) * d
                    add(Fern(bx, by, bx + cos(b) * twig, by + sin(b) * twig, d / len, stem = false))
                }
                d += 4
            }
        }
    }
    private val flakes = List(if (big) 34 else 0) {
        Flake(rnd.next() * w, rnd.next() * h, 14 + rnd.next() * 26, 2 + rnd.next() * 5, rnd.next() * TAU, rnd.next() > .55f)
    }

    override fun shake(t: Float) = if (big) jolt(t - HIT, .24f, 5f) else Offset.Zero

    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, TalkLine.SNOW, from, to, t / HIT, if (big) 6f else 1f)
        val grow = inOut((k - .12f) / 1.2f)
        if (big && grow > 0) frost(px, grow)
        goo(px, to.x, to.y + (if (big) 5 * inOut((k - .5f) / 2) else 0f), blobs, emptyList(), k,
            Layer(ink(0x6f9fd2), if (big) 1.4f else .6f, 0f, .03f, 1f),
            Layer(ink(0xc6def6), 0f, 0f, 0f, 1f),
            Layer(ink(0xffffff), if (big) -1.4f else -.6f, -.06f, -.09f, .86f))
        for (l in lumps) {
            val loose = if (l.fall > .45f) max(0f, k - .5f - l.fall * .9f) else 0f
            val slide = 200 * loose * loose
            val x = to.x + l.x
            val y = to.y + l.y + slide
            val r = l.r * back(k / .15f)
            px.disc(x + .8f, y + 1.2f, r, ink(0x9cc4ec))
            px.disc(x, y, r * .92f, ink(if (slide > 0) 0xf4faff else 0xe6f2fe))
        }
        spray(px, to, bits, k, 0xffffff, 0xd3e8fc, 0xffffff)
        for (f in flakes) {
            val x = f.x + sin(k * 2 + f.phase) * f.sway
            val y = (f.y + f.v * k) % h
            px.set(x, y, ink(0xffffff))
            if (f.star) {
                val c = ink(0xe6f2fe)
                px.set(x + 1, y, c); px.set(x - 1, y, c); px.set(x, y + 1, c); px.set(x, y - 1, c)
            }
        }
        px.dissolve((t - length + .5f) / .5f)
    }

    private fun frost(px: TalkPixels, grow: Float) {
        for (y in 0 until h) for (x in 0 until w) {
            val edge = min(min(x, w - 1 - x).toFloat(), min(y, h - 1 - y) * .85f) / (unit * .34f)
            if (edge > 1.1f) continue
            val v = grow * 1.05f - edge - rough[(y shr 2) * roughWidth + (x shr 2)] * .3f
            if (v > TalkPixels.shade(x, y) * .9f) px.buf[y * w + x] = ink(if (v > .55f) 0xf4faff else if (v > .3f) 0xd3e8fc else 0xa9cdf0, 232)
        }
        for (f in ferns) {
            val shown = clamp((grow - f.start * .75f) / .25f)
            val k = if (f.stem) grow else shown
            if (shown > 0) px.line(f.x0, f.y0, mix(f.x0, f.x1, k), mix(f.y0, f.y1, k), 0f, ink(0xffffff))
        }
    }
}

private class Fizz(val x: Float, val y: Float, val v: Float, val r: Float, val phase: Float)
private class Spill(val vx: Float, val vy: Float, val r: Float, val c: Int)

private class Cheers(val to: TalkPoint, val w: Int, val h: Int, unit: Float, rnd: TalkRandom) : TalkEffect(2.7f, FIRST, FIRST + .08f) {
    private val scale = unit / 130
    private val fizz = List(60) { Fizz(rnd.next() * w, rnd.next() * h, 45 + rnd.next() * 80, 1 + rnd.next() * 2.8f, rnd.next() * TAU) }
    private val spill = List(2) { List(34) { i -> Spill((rnd.next() - .5f) * 150, -70 - rnd.next() * 130, 1.4f + rnd.next() * 3.2f, if (i % 3 != 0) 0xffffff else 0xffc53d) } }

    private fun since(t: Float) = t - (if (t >= SECOND) SECOND else FIRST)
    override fun shake(t: Float) = jolt(since(t), .2f, 5f)

    override fun draw(px: TalkPixels, t: Float) {
        val show = clamp((t - .2f) / .5f)
        for (b in fizz) {
            val y = wrap(b.y - b.v * t, h.toFloat())
            val x = b.x + sin(t * 4 + b.phase) * 2
            if (y < h * (1 - show)) continue
            px.disc(x, y, b.r + .7f, ink(0xe89f35, 225))
            px.disc(x, y, b.r * .8f, ink(0xffd25d, 225))
            px.set(x - b.r * .4f, y - b.r * .4f, ink(0xfffbe0))
        }
        val apart = when {
            t < FIRST -> 86 * (1 - (t / FIRST) * (t / FIRST))
            t < SECOND -> 17 * sin((t - FIRST) / (SECOND - FIRST) * PI.toFloat())
            else -> 5 * out((t - SECOND) / .3f)
        }
        val lean = .2f - min(.2f, apart * .012f)
        val lift = if (t > SECOND) sin(t * 6) * 1.6f else 0f
        val x = w / 2f
        val y = to.y - 24 * scale
        val since = since(t)
        if (since >= 0 && since < .24f) spikes(px, x, y, 15f, 20 + 62 * out(since / .12f), 14, if (t >= SECOND) .2f else 0f, if (since < .1f) 0xffffff else 0xffd25d)
        mug(px, x - (23.5f + apart) * scale, to.y + lift, lean, -1, t * 9)
        mug(px, x + (23.5f + apart) * scale, to.y - lift, -lean, 1, t * 9 + 2)
        if (since >= 0 && since < .1f) px.disc(x, y, 9 * (1 - since / .1f) + 2, ink(0xffffff))
        spill.forEachIndexed { i, drops ->
            val k = t - (if (i == 0) FIRST else SECOND)
            if (k >= 0 && k <= 1.2f) for (d in drops) px.disc(x + d.vx * k, y - 6 + d.vy * k + 260 * k * k, d.r * (1 - k * .5f), ink(d.c))
        }
        px.dissolve((t - length + .4f) / .4f)
    }

    /** One beer mug, tilted by [turn]; [side] is where the handle goes. */
    private fun mug(px: TalkPixels, x: Float, y: Float, turn: Float, side: Int, wobble: Float) {
        val cos = cos(turn) * scale
        val sin = sin(turn) * scale
        fun disc(u: Float, v: Float, r: Float, c: Int) = px.disc(x + u * cos - v * sin, y + u * sin + v * cos, r * scale, ink(c))
        fun quad(u0: Float, u1: Float, v0: Float, u2: Float, u3: Float, v1: Float, c: Int) = px.poly(ink(c),
            x + u0 * cos - v0 * sin, y + u0 * sin + v0 * cos, x + u1 * cos - v0 * sin, y + u1 * sin + v0 * cos,
            x + u3 * cos - v1 * sin, y + u3 * sin + v1 * cos, x + u2 * cos - v1 * sin, y + u2 * sin + v1 * cos)
        for (pass in 0..1) for (i in 0..26) {
            val a = mix(-1.35f, 1.35f, i / 26f)
            disc(side * (20 + cos(a) * 14), 1 + sin(a) * 15, if (pass == 0) 4.6f else 3f, if (pass == 0) 0x2a1c33 else 0xd5e6fb)
        }
        quad(-24f, 24f, -27f, -22f, 22f, 31f, 0x2a1c33)
        quad(-22.4f, 22.4f, -26f, -20.4f, 20.4f, 29.4f, 0xd5e6fb)
        quad(-19f, 19f, -22f, -17.4f, 17.4f, 24f, 0xf0a52c)
        quad(-19f, 13f, -22f, -17.4f, 11.6f, 24f, 0xffc53d)
        quad(-15.5f, -11f, -20f, -14.4f, -10.4f, 21f, 0xffeb98)
        quad(-3f, -1.4f, -18f, -3f, -1.4f, 21f, 0xf0a52c)
        quad(5f, 6.6f, -18f, 5f, 6.6f, 21f, 0xf0a52c)
        for (pass in 0..1) for (i in 0 until 7) {
            disc(-20 + i * 6.7f, -27f + (if (pass == 0) 2 else 0) + (if (i % 2 == 1) -4 else 0) + sin(wobble + i) * 1.1f, 7f + i % 3, if (pass == 0) 0xb9c1dc else 0xffffff)
        }
        disc(-side * 13f, -18f, 4.4f, 0xffffff)
        disc(-side * 13f, -12f, 3.2f, 0xffffff)
    }

    private companion object {
        const val FIRST = .46f
        const val SECOND = 1.02f
    }
}

/** A friendly thing handed over: it lands on the seat and gives a little hop. */
private class Gift(val line: TalkLine, val from: TalkPoint, val to: TalkPoint) : TalkEffect(HIT + 1.3f, HIT) {
    override fun draw(px: TalkPixels, t: Float) {
        val k = t - HIT
        if (k < 0) return flight(px, line, from, to, t / HIT, 1f)
        px.sprite(line, to.x, to.y - abs(sin(k * 8)) * 4 * clamp(1 - k), 1.15f, sin(k * 11) * .12f * clamp(1.1f - k))
        px.dissolve((k - 1.05f) / .25f)
    }
}

/** A face popping up over its own seat. */
private class Pop(val line: TalkLine, val to: TalkPoint) : TalkEffect(1.7f, .15f) {
    override fun draw(px: TalkPixels, t: Float) {
        val s = back(t / .22f) * (if (t > 1.45f) 1 - (t - 1.45f) / .25f else 1f)
        if (s > .1f) px.sprite(line, to.x, to.y - abs(sin(t * 9)) * 4 * clamp(1.3f - t), s * 1.25f, sin(t * 13) * .09f)
    }
}

private val GOLD = intArrayOf(0x6e3f12, 0xffd25d, 0xeda63a, 0xfff0ba)

/** Round head shared by the three moods; every feature is placed in head radii. */
private fun head(px: TalkPixels, x: Float, y: Float, r: Float, sx: Float, sy: Float, skin: IntArray) {
    px.oval(x, y, r * sx + 1.8f, r * sy + 1.8f, ink(skin[0]))
    px.oval(x, y, r * sx, r * sy, ink(skin[2]))
    px.oval(x - r * .05f, y - r * .07f, r * sx * .94f, r * sy * .93f, ink(skin[1]))
    px.oval(x - r * .45f * sx, y - r * .56f * sy, r * .2f, r * .11f, ink(skin[3]))
}

private class Tear(val side: Int, val wait: Float, val vx: Float, val vy: Float, val r: Float)
private class Ha(val x: Float, val y: Float, val s: Float, val wait: Float, val turn: Float)

private class Laugh(val from: TalkPoint, val to: TalkPoint, w: Int, h: Int, unit: Float, rnd: TalkRandom) : TalkEffect(2.6f, .3f) {
    private val size = unit * .331f
    private val words = List(7) { i -> Ha(w * WORDS[i * 3], h * WORDS[i * 3 + 1], WORDS[i * 3 + 2] * min(1f, unit / 130), .3f + i * .13f, (rnd.next() - .5f) * .4f) }
    private val tears = List(34) { i -> Tear(if (i % 2 == 1) 1 else -1, .25f + i * .055f, 26 + rnd.next() * 50, -40 - rnd.next() * 50, 1.2f + rnd.next() * 1.8f) }

    override fun shake(t: Float) = if (t > .3f && t < 2) Offset(0f, max(0f, sin((t - .3f) * TAU * 3.2f)) * 2.4f) else Offset.Zero

    override fun draw(px: TalkPixels, t: Float) {
        val enter = back(t / .3f)
        val hop = if (t > .3f) abs(sin((t - .3f) * TAU * 3.2f)) else 0f
        val x = mix(from.x, to.x, out(t / .3f))
        val y = mix(from.y, to.y, out(t / .3f)) - hop * 9
        val r = size * max(.1f, enter)
        val sx = 1 + (.5f - hop) * .1f
        head(px, x, y, r, sx, 1 - (.5f - hop) * .12f, GOLD)
        if (enter > .6f) face(px, x, y, r, sx, hop)
        for (d in tears) {
            val k = t - d.wait
            if (k < 0 || k > .75f || d.wait > 2) continue
            val dx = x + d.side * (r * .66f + d.vx * k)
            val dy = y - r * .12f + d.vy * k + 210 * k * k
            px.disc(dx, dy, d.r, ink(0x62bdf5))
            px.set(dx - .6f, dy - .6f, ink(0xe3f5ff))
        }
        for (o in words) {
            val k = t - o.wait
            if (k > 0) px.ha(o.x, o.y - abs(sin((t - .3f) * TAU * 1.6f + o.x)) * 5, o.s * back(k / .2f), o.turn + sin(t * 9 + o.x) * .1f)
        }
        px.dissolve((t - length + .35f) / .35f)
    }

    private fun face(px: TalkPixels, x: Float, y: Float, r: Float, sx: Float, hop: Float) {
        val dark = ink(0x3a2230)
        for (side in -1..1 step 2) {
            val ex = x + side * r * .42f * sx
            val ey = y - r * .2f
            px.line(ex - r * .19f, ey + r * .09f, ex, ey - r * .1f, 1.9f, dark)
            px.line(ex, ey - r * .1f, ex + r * .19f, ey + r * .09f, 1.9f, dark)
            px.oval(x + side * r * .68f * sx, y + r * .14f, r * .13f, r * .07f, ink(0xffa07a))
        }
        val open = r * (.36f + hop * .2f)
        val top = y + r * .12f
        for (pass in 0..1) for (j in 0..open.toInt()) {
            val rim = 1 - pass
            val d = j / (open + .5f * rim)
            if (d >= 1) continue
            val half = r * .5f * sqrt(1 - d * d) + 1.6f * rim
            px.row(cell(x - half), cell(x + half), cell(top + j + rim),
                if (pass == 0) dark else ink(if (j < r * .12f) 0xffffff else if (j > open * .62f) 0xff8fab else 0x8a2f43))
        }
    }

    private companion object {
        /** x, y and scale of each 哈, around the head and below the board. */
        val WORDS = floatArrayOf(.19f, .7f, 3f, .5f, .73f, 3f, .81f, .7f, 3f, .17f, .25f, 2f, .83f, .25f, 2f, .34f, .88f, 3f, .68f, .88f, 3f)
    }
}

private class Air(val x: Float, val r: Float, val speed: Float, val phase: Float)

/** Cries until the tears have flooded half the screen. */
private class Cry(val from: TalkPoint, val to: TalkPoint, val w: Int, val h: Int, unit: Float, rnd: TalkRandom) : TalkEffect(3.5f, .3f, 1.9f) {
    private val size = unit * .323f
    private val bubbles = List(16) { Air(rnd.next() * w, 1 + rnd.next() * 2.4f, 16 + rnd.next() * 28, rnd.next() * h) }

    override fun draw(px: TalkPixels, t: Float) {
        val enter = back(t / .3f)
        val r = size * max(.1f, enter)
        val level = h * .56f * inOut((t - .5f) / 1.7f) * (1 - inOut((t - 2.75f) / .7f))
        val surface = h - level
        val x = mix(from.x, to.x, out(t / .3f)) + (if (t > .3f) sin(t * 21) * .8f else 0f)
        val y = mix(from.y, to.y, out(t / .3f)) + (if (level > 4) sin(t * 5) * 1.6f else 0f)
        head(px, x, y, r, 1f, 1f, GOLD)
        if (enter > .6f) face(px, x, y, r, t)
        if (t > .42f && t < 2.8f) for (side in -1..1 step 2) stream(px, x + side * r * .44f, y + r * .02f, r, surface, t)
        if (level > 1) for (i in 0 until w) {
            val top = cell(surface + sin(i * .11f + t * 5) * 2.4f + sin(i * .05f - t * 3.4f) * 1.8f)
            for (j in max(0, top) until h) {
                val deep = (j - top) / (h * .5f)
                px.buf[j * w + i] = if (j < top + 2) ink(0xe3f5ff, 245) else if (TalkPixels.shade(i, j) < deep) ink(0x2a6fc0, 226) else ink(0x459fe6, 218)
            }
        }
        if (level > 12) for (b in bubbles) {
            val up = h - (b.phase + t * b.speed) % max(1f, level - 6)
            px.disc(b.x + sin(t * 4 + b.phase) * 2, up, b.r, ink(0x8fd0fa, 235))
            px.set(b.x - .7f, up - .7f, ink(0xffffff))
        }
        px.dissolve((t - length + .25f) / .25f)
    }

    private fun face(px: TalkPixels, x: Float, y: Float, r: Float, t: Float) {
        val dark = ink(0x3a2230)
        for (side in -1..1 step 2) {
            val ex = x + side * r * .44f
            val ey = y - r * .12f
            px.line(ex - side * r * .2f, ey - r * .36f, ex + side * r * .17f, ey - r * .22f, 1.6f, dark)
            px.line(ex - r * .2f, ey, ex, ey + r * .08f, 1.8f, dark)
            px.line(ex, ey + r * .08f, ex + r * .2f, ey, 1.8f, dark)
        }
        val gape = r * (.17f + .05f * sin(t * 15))
        px.oval(x, y + r * .46f, r * .29f, gape + 1.6f, dark)
        px.oval(x, y + r * .46f, r * .24f, gape, ink(0x8a2f43))
        px.oval(x, y + r * .46f + gape * .5f, r * .16f, gape * .45f, ink(0xff8fab))
    }

    private fun stream(px: TalkPixels, cx: Float, top: Float, r: Float, surface: Float, t: Float) {
        val reach = min(surface + 3, top + (t - .42f) * 420)
        var j = cell(top)
        while (j < reach) {
            val wide = r * .13f + min(4f, (j - top) * .05f) + sin(j * .22f - t * 26) * .8f
            px.row(cell(cx - wide - 1), cell(cx + wide + 1), j, ink(0x2f86cf))
            px.row(cell(cx - wide), cell(cx + wide), j, ink(0x62bdf5))
            if ((j - (t * 130).toInt()) and 15 < 9) cell(cx - wide * .4f).let { px.row(it, it + 1, j, ink(0xd5f0ff)) }
            j++
        }
        if (reach > surface) for (i in 0 until 6) {
            val a = (t * 3 + i / 6f) % 1
            px.disc(cx + (i - 2.5f) * 5 * a * 1.6f, surface - sin(a * PI.toFloat()) * 11, 1.5f * (1 - a) + .5f, ink(0xd5f0ff))
        }
    }
}

/** Boils over while the bottom of the screen burns. */
private class Angry(val from: TalkPoint, val to: TalkPoint, val w: Int, val h: Int, unit: Float, val rnd: TalkRandom) : TalkEffect(2.8f, .3f, 1.5f) {
    private val size = unit * .3154f
    private val rows = cell(h * .62f)
    private val fire = FloatArray(w * rows)
    private var ticks = 0

    override fun shake(t: Float) = if (t > .5f && t < 2) Offset(sin(t * 70) * 1.8f, 0f) else Offset.Zero

    /** The classic fire automaton: each cell copies a cooler version of the one below it. */
    private fun burn(seconds: Float) {
        val until = (seconds * 130).toInt()
        while (ticks < until) {
            val lit = if (ticks < 235) 11.9f else max(0f, 11.9f - (ticks - 235) * .16f)
            val time = ticks / 60f
            for (x in 0 until w) {
                val tongue = .74f + .26f * sin(x * .16f + time * 2.3f) * sin(x * .071f - time * 1.7f + 1)
                fire[(rows - 1) * w + x] = lit * tongue * (.86f + rnd.next() * .14f)
            }
            for (y in 0 until rows - 1) for (x in 0 until w) {
                val drift = (x + (rnd.next() * 3).toInt() - 1).coerceIn(0, w - 1)
                fire[y * w + x] = max(0f, fire[(y + 1) * w + drift] - rnd.next() * .2f)
            }
            ticks++
        }
    }

    override fun draw(px: TalkPixels, t: Float) {
        val enter = back(t / .3f)
        val rage = inOut((t - .3f) / .6f)
        val r = size * max(.1f, enter) * (1 + rage * .12f)
        val x = mix(from.x, to.x, out(t / .3f)) + (if (rage > .2f) sin(t * 68) * 1.4f else 0f)
        val y = mix(from.y, to.y, out(t / .3f))
        burn(max(0f, t - .25f))
        for (i in fire.indices) {
            val c = RAMP[fire[i].toInt()]
            if (c != 0) px.buf[(h - rows) * w + i] = c
        }
        // Puffs of steam from the ears once it boils over.
        if (rage > .7f) for (side in -1..1 step 2) for (i in 0 until 4) {
            val a = (t * 1.7f + i / 4f) % 1
            px.disc(x + side * (r + 2 + a * 24), y - r * .2f - a * 12, 2.2f + a * 5 * (1 - a * .5f), ink(if (a < .5f) 0xf0eefa else 0xb9c1dc))
        }
        head(px, x, y, r, 1f, 1f, if (rage > .66f) RED else if (rage > .3f) ORANGE else GOLD)
        if (enter > .6f) face(px, x, y, r)
        px.dissolve((t - length + .4f) / .4f)
    }

    private fun face(px: TalkPixels, x: Float, y: Float, r: Float) {
        val dark = ink(0x3a1420)
        for (side in -1..1 step 2) {
            px.oval(x + side * r * .42f, y - r * .05f, r * .17f, r * .17f, ink(0xffffff))
            px.oval(x + side * r * .36f, y - r * .01f, r * .08f, r * .1f, dark)
            px.line(x + side * r * .68f, y - r * .42f, x + side * r * .17f, y - r * .16f, r * .075f, dark)
        }
        val mw = r * .42f
        val mh = r * .15f
        val my = y + r * .46f
        px.rect(x - mw - 2, my - mh - 2, mw * 2 + 4, mh * 2 + 4, dark)
        px.rect(x - mw, my - mh, mw * 2, mh * 2, ink(0xffffff))
        px.rect(x - mw, my - .5f, mw * 2, 1f, dark)
        for (i in -2..2) px.rect(x + i * mw * .4f, my - mh, 1f, mh * 2, dark)
    }

    private companion object {
        val RED = intArrayOf(0x55121c, 0xe8432f, 0xb92a2b, 0xff9d7c)
        val ORANGE = intArrayOf(0x6b2114, 0xf57a3c, 0xd0532b, 0xffc79a)
        val RAMP = intArrayOf(0, 0x2c1526, 0x4d1a2c, 0x76202f, 0xa32c2d, 0xc9402c, 0xe85a2a, 0xf8812f, 0xffa935, 0xffcf52, 0xffeb98, 0xfffbe0)
            .map { if (it == 0) 0 else ink(it, 236) }.toIntArray()
    }
}

private class Star(val x: Float, val y: Float, val d: Float, val r: Float, val wait: Float, val c: Int)

private class Praise(val to: TalkPoint, unit: Float, rnd: TalkRandom) : TalkEffect(2.4f, SLAM) {
    private val disc = unit * .4154f
    // A whole scale keeps the thumb's own pixels even.
    private val scale = max(2, cell(unit / 26)).toFloat()
    private val stars = List(22) { i ->
        val a = (i + rnd.next() * .6f) / 22 * TAU
        Star(cos(a), sin(a), 20 + rnd.next() * 62, 2 + rnd.next() * 3.4f, rnd.next() * .14f, STARS[i % 3])
    }

    override fun shake(t: Float) = jolt(t - SLAM, .3f, 6f)

    override fun draw(px: TalkPixels, t: Float) {
        val k = t - SLAM
        if (k > 0) {
            rays(px, k)
            val open = back(k / .2f)
            px.disc(to.x, to.y, disc * open, ink(0x9f6c27))
            px.disc(to.x, to.y, (disc - 2) * open, ink(0xffd25d))
            px.disc(to.x, to.y, (disc - 9) * open, ink(0xfff0ba))
        }
        val near = clamp(t / SLAM)
        px.sprite(TalkLine.PRAISE, to.x + 1, to.y,
            if (k < 0) mix(scale * 2, scale, near * near) else scale * (1 + .16f * sin(min(k, .3f) / .3f * PI.toFloat())),
            if (k < 0) -.5f * (1 - t / SLAM) else -.12f * sin(k * 7) * exp(-k * 1.6f))
        if (k > 0) for (p in stars) {
            val f = out((k - p.wait) / .7f)
            val r = p.r * (1 - clamp((k - 1.1f) / .7f))
            if (f <= 0 || r < .6f) continue
            val x = to.x + p.x * (disc - 6 + p.d * f)
            val y = to.y + p.y * (disc - 6 + p.d * f * 1.5f)
            for (rim in 1 downTo 0) {
                val c = ink(if (rim == 1) 0x2a1c33 else p.c)
                px.poly(c, x, y - r * 1.7f - rim, x + r * .6f + rim, y, x, y + r * 1.7f + rim, x - r * .6f - rim, y)
                px.poly(c, x - r * 1.7f - rim, y, x, y - r * .6f - rim, x + r * 1.7f + rim, y, x, y + r * .6f + rim)
            }
        }
        px.dissolve((t - length + .35f) / .35f)
    }

    private fun rays(px: TalkPixels, k: Float) {
        val reach = 150 * out(k / .35f)
        for (i in 0 until 12) {
            val a = i / 12f * TAU + k * .35f
            val b = a + TAU / 34
            px.poly(ink(if (i % 2 == 1) 0xffd25d else 0xffe9a8, 226), to.x, to.y, to.x + cos(a) * reach, to.y + sin(a) * reach, to.x + cos(b) * reach, to.y + sin(b) * reach)
        }
        // Keep the rays airy: only the burst itself is solid.
        for (y in 0 until px.h) for (x in 0 until px.w) {
            val d = hypot(x - to.x, y - to.y) / 138
            if (d > .42f && TalkPixels.shade(x, y) < (d - .42f) * 1.5f) px.buf[y * px.w + x] = 0
        }
    }

    private companion object {
        const val SLAM = .3f
        val STARS = intArrayOf(0xffd25d, 0x8de7c5, 0xc8c0ff)
    }
}
