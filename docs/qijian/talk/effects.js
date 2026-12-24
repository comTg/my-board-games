/*
 * Full-screen reactions, drawn into a coarse pixel buffer (one cell = 3dp) and scaled up without smoothing.
 * Everything here is plain fills over an int buffer, so the same code can move to a Compose bitmap.
 *
 * An effect is { length, hit, still?, draw(px, t), shake?(t) }, all in seconds since the throw.
 * [hit] is when it lands; [still] is the one frame shown when animations are turned off.
 */
(() => {
  'use strict';
  const TAU = Math.PI * 2;
  const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v));
  const mix = (a, b, k) => a + (b - a) * k;
  const out = (k) => 1 - (1 - clamp(k)) ** 3;
  const inOut = (k) => { k = clamp(k); return k * k * (3 - 2 * k); };
  const back = (k) => { k = clamp(k) - 1; return 1 + 2.7 * k ** 3 + 1.7 * k ** 2; };
  // 0xRRGGBB to the little-endian ABGR word ImageData uses.
  const rgb = (hex, a = 255) => ((a << 24) | ((hex & 255) << 16) | (hex & 0xff00) | (hex >> 16)) >>> 0;
  const random = (seed) => () => {
    seed = (Math.imul(seed, 1103515245) + 12345) & 0x7fffffff;
    return (seed >> 8) / 0x7fffff;
  };

  const BAYER = (() => {
    let m = [0];
    for (let n = 1; n < 8; n *= 2) {
      const next = [];
      for (let y = 0; y < n * 2; y++) for (let x = 0; x < n * 2; x++) {
        next.push(4 * m[(y % n) * n + (x % n)] + [0, 2, 3, 1][(y >= n ? 2 : 0) + (x >= n ? 1 : 0)]);
      }
      m = next;
    }
    return m.map((v) => (v + 0.5) / 64);
  })();

  class Pixels {
    constructor(w, h) {
      this.w = w; this.h = h;
      this.image = new ImageData(w, h);
      this.buf = new Uint32Array(this.image.data.buffer);
    }
    clear() { this.buf.fill(0); }
    set(x, y, c) {
      x = Math.round(x); y = Math.round(y);
      if (x >= 0 && y >= 0 && x < this.w && y < this.h) this.buf[y * this.w + x] = c;
    }
    row(x0, x1, y, c) {
      if (y < 0 || y >= this.h) return;
      x0 = Math.max(0, x0); x1 = Math.min(this.w - 1, x1);
      if (x1 >= x0) this.buf.fill(c, y * this.w + x0, y * this.w + x1 + 1);
    }
    rect(x, y, w, h, c) {
      x = Math.round(x); y = Math.round(y); w = Math.round(w); h = Math.round(h);
      for (let j = 0; j < h; j++) this.row(x, x + w - 1, y + j, c);
    }
    oval(cx, cy, rx, ry, c) {
      if (rx <= 0 || ry <= 0) return;
      for (let y = Math.ceil(cy - ry); y <= cy + ry; y++) {
        const half = rx * Math.sqrt(Math.max(0, 1 - ((y - cy) / ry) ** 2));
        this.row(Math.round(cx - half), Math.round(cx + half), y, c);
      }
    }
    disc(cx, cy, r, c) { this.oval(cx, cy, r, r, c); }
    /** Any convex polygon, points as x,y pairs. */
    poly(points, c) {
      let top = Infinity, bottom = -Infinity;
      for (let i = 1; i < points.length; i += 2) { top = Math.min(top, points[i]); bottom = Math.max(bottom, points[i]); }
      for (let y = Math.ceil(top); y <= bottom; y++) {
        let a = Infinity, b = -Infinity;
        for (let i = 0; i < points.length; i += 2) {
          const j = (i + 2) % points.length;
          const [x0, y0, x1, y1] = [points[i], points[i + 1], points[j], points[j + 1]];
          if ((y0 <= y) === (y1 <= y) && y0 !== y && y1 !== y) continue;
          const x = y0 === y1 ? x0 : x0 + (x1 - x0) * clamp((y - y0) / (y1 - y0));
          a = Math.min(a, x); b = Math.max(b, x);
        }
        if (b >= a) this.row(Math.round(a), Math.round(b), y, c);
      }
    }
    line(x0, y0, x1, y1, r, c) {
      const n = Math.max(1, Math.ceil(Math.hypot(x1 - x0, y1 - y0)));
      for (let i = 0; i <= n; i++) {
        const x = mix(x0, x1, i / n), y = mix(y0, y1, i / n);
        if (r < 0.8) this.set(x, y, c); else this.disc(x, y, r, c);
      }
    }
    sprite(name, cx, cy, scale = 1, turn = 0) {
      const art = SPRITES[name];
      const half = 8 * scale, cos = Math.cos(turn), sin = Math.sin(turn), reach = Math.ceil(half * 1.42);
      for (let dy = -reach; dy < reach; dy++) for (let dx = -reach; dx < reach; dx++) {
        const u = Math.floor(((dx + 0.5) * cos + (dy + 0.5) * sin + half) / scale);
        const v = Math.floor((-(dx + 0.5) * sin + (dy + 0.5) * cos + half) / scale);
        if (u < 0 || v < 0 || u > 15 || v > 15) continue;
        const c = art[v * 16 + u];
        if (c) this.set(Math.round(cx) + dx, Math.round(cy) + dy, c);
      }
    }
    /** The character 哈, outlined. */
    ha(cx, cy, scale, turn) {
      const cos = Math.cos(turn), sin = Math.sin(turn), half = 6 * scale + 2, reach = Math.ceil(half * 1.42);
      const ink = (u, v) => HA[Math.floor(v / scale + 6)]?.[Math.floor(u / scale + 6)] === '#';
      for (let dy = -reach; dy <= reach; dy++) for (let dx = -reach; dx <= reach; dx++) {
        const u = dx * cos + dy * sin, v = -dx * sin + dy * cos;
        const edge = ink(u - 1, v - 1) || ink(u + 1, v) || ink(u - 1, v) || ink(u, v + 1) || ink(u, v - 2);
        if (ink(u, v) || edge) this.set(Math.round(cx) + dx, Math.round(cy) + dy, rgb(ink(u, v) ? 0xfff0ba : 0x9a4a1e));
      }
    }
    /** Removes cells in an ordered pattern instead of fading them. */
    dissolve(k) {
      if (k <= 0) return;
      for (let y = 0; y < this.h; y++) for (let x = 0; x < this.w; x++) {
        if (BAYER[(y & 7) * 8 + (x & 7)] < k) this.buf[y * this.w + x] = 0;
      }
    }
  }

  const HA = `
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
.............`.trim().split('\n');
  const INK = {
    k: 0x2a1c33, K: 0xb08a6b, w: 0xffffff, W: 0xe9ecf6,
    r: 0xe23b34, R: 0xb0222f, o: 0xff8a6b, g: 0x58b368, G: 0x2f7d4f,
    e: 0xfff1d8, E: 0xe6c79c, h: 0xffffff,
    b: 0x4a5486, B: 0x7f8bc0, l: 0xa9b5e6,
    y: 0xffd25d, Y: 0xe89f35, L: 0xffeeb0,
    p: 0xff8fab, P: 0xd9517a, q: 0xffc4d3,
    c: 0x62bdf5, C: 0xbfe6ff, m: 0x8a2f43, a: 0xf2683f, A: 0xc23f2c, n: 0x5a6bb8, N: 0x3f4c8c, s: 0xcfe4fa, S: 0x8fb8e4,
  };
  const ART = {
    tomato: `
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
....RRRRRRRR....`,
    egg: `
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
......EEEE......`,
    bomb: `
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
.....BBBBB......`,
    rose: `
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
......GG........`,
    slipper: `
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
.....NNNNNN.....`,
    bucket: `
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
................`,
    snow: `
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
................`,
    cheers: `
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
................`,
    laugh: `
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
.....YYYYYY.....`,
    cry: `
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
.cCcc.YYYYYccCcc`,
    praise: `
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
......kkkkk.....`,
    angry: `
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
.....AAAAAA.....`,
  };
  const SPRITES = Object.fromEntries(Object.entries(ART).map(([name, art]) => [name,
    Uint32Array.from(art.trim().split('\n').join('').padEnd(256, '.').slice(0, 256), (ch) => ch === '.' ? 0 : rgb(INK[ch]))]));

  /** Where a thrown thing is before it lands: it swells and spins toward the glass. */
  function flight(px, name, from, to, k, size) {
    const e = clamp(k) ** 1.6;
    const arc = Math.sin(clamp(k) * Math.PI) * -16 * (size > 1 ? 1 : 0.8);
    px.sprite(name, mix(from.x, to.x, e), mix(from.y, to.y, e) + arc, mix(1, size, clamp(k) ** 3), k * TAU * 0.9);
  }

  /** The pieces of one splat, relative to its centre. [far] is how far the fingers reach, in radii. */
  function splash(rnd, R, fingers, far, tall) {
    const blobs = [{ x: 0, y: 0, r: R * 0.66 }];
    for (let i = 0; i < 8; i++) {
      const a = (i + rnd() * 0.6) / 8 * TAU, d = R * (0.5 + rnd() * 0.16);
      blobs.push({ x: Math.cos(a) * d, y: Math.sin(a) * d * tall, r: R * (0.24 + rnd() * 0.15) });
    }
    for (let i = 0; i < fingers; i++) {
      const a = (i + rnd() * 0.9) / fingers * TAU, len = R * (0.95 + rnd() ** 1.7 * far), neck = 0.035 + rnd() * 0.04;
      const bulb = R * (0.06 + rnd() * 0.09), steps = Math.ceil((len - R * 0.6) / 1.5);
      for (let k = 0; k <= steps; k++) {
        const f = k / steps, d = mix(R * 0.6, len, f);
        blobs.push({ x: Math.cos(a) * d, y: Math.sin(a) * d * tall, r: R * (0.21 * (1 - f) ** 2.6 + neck) });
      }
      blobs.push({ x: Math.cos(a) * len, y: Math.sin(a) * len * tall, r: bulb });
      if (rnd() > 0.35) {
        const drop = len + bulb + R * (0.1 + rnd() * 0.4), turn = a + (rnd() - 0.5) * 0.25;
        blobs.push({ x: Math.cos(turn) * drop, y: Math.sin(turn) * drop * tall, r: R * (0.025 + rnd() * 0.055) });
      }
    }
    return blobs;
  }
  function drips(rnd, R, count, tall) {
    return Array.from({ length: count }, (_, i) => {
      const x = mix(-0.68, 0.68, (i + rnd() * 0.8) / count);
      return {
        x: x * R, y: R * tall * Math.sqrt(0.5 - x * x), w: Math.max(0.6, R * (0.028 + rnd() * 0.03)),
        len: R * (0.4 + rnd() * 1.05), wait: rnd() * 0.35,
      };
    });
  }
  /** Draws the same shape several times, each layer smaller and brighter, which shades it like clay. */
  function goo(px, at, blobs, runs, t, layers) {
    const grow = back(t / 0.17);
    for (const { c, grow: extra, dx, dy, k } of layers) {
      for (const b of blobs) {
        const r = b.r * k * mix(0.5, 1, clamp(t / 0.12)) + extra;
        if (r > 0.35) px.disc(at.x + b.x * grow + dx * b.r, at.y + b.y * grow + dy * b.r, r, c);
      }
      for (const d of runs) {
        const len = d.len * inOut((t - 0.12 - d.wait) / 1.5);
        if (len < 0.5) continue;
        const r = d.w * k + extra;
        if (r <= 0.35) continue;
        px.rect(at.x + d.x - r, at.y + d.y, r * 2 + 1, len, c);
        px.disc(at.x + d.x, at.y + d.y + len, r + d.w * 0.5, c);
      }
    }
  }
  /** Bits thrown off by a hit, under gravity. */
  function chips(rnd, count, speed) {
    return Array.from({ length: count }, () => {
      const a = rnd() * TAU, v = speed * (0.4 + rnd() * 0.75);
      return { vx: Math.cos(a) * v, vy: Math.sin(a) * v - speed * 0.35, r: 0.6 + rnd() * 1.6, spin: rnd() * TAU, kind: rnd() };
    });
  }

  const HIT = 0.45;

  function tomato(px0, { from, to, R }, rnd) {
    const big = R > 20, tall = big ? 1.22 : 1;
    const blobs = splash(rnd, R, big ? 14 : 8, big ? 0.85 : 0.6, tall), runs = drips(rnd, R, big ? 9 : 3, tall);
    const bits = chips(rnd, big ? 26 : 8, big ? 120 : 50);
    const seeds = Array.from({ length: big ? 24 : 0 }, () => {
      const a = rnd() * TAU, d = Math.sqrt(rnd()) * R * 0.74;
      return { x: Math.cos(a) * d, y: Math.sin(a) * d * tall, turn: rnd() * TAU, slide: 3 + rnd() * 13 };
    });
    const pulp = Array.from({ length: big ? 9 : 0 }, () => {
      const a = rnd() * TAU, d = Math.sqrt(rnd()) * R * 0.62;
      return { x: Math.cos(a) * d, y: Math.sin(a) * d * tall, rx: 4 + rnd() * 5, ry: 3 + rnd() * 3 };
    });
    const length = HIT + (big ? 2.6 : 1.3);
    return {
      length, hit: HIT,
      shake: big ? (t) => jolt(t - HIT, 0.24, 4) : undefined,
      draw(px, t) {
        const k = t - HIT;
        if (k < 0) return flight(px, 'tomato', from, to, t / HIT, big ? 6 : 1);
        const at = { x: to.x, y: to.y + (big ? 7 : 1) * inOut((k - 0.4) / 2) };
        goo(px, at, blobs, runs, k, [
          { c: rgb(0x7c1226), grow: big ? 1.4 : 0.6, dx: 0, dy: 0.02, k: 1 },
          { c: rgb(0xc9252f), grow: 0, dx: 0, dy: 0, k: 1 },
          { c: rgb(0xe8413a), grow: big ? -1.2 : -0.6, dx: -0.05, dy: -0.07, k: 0.86 },
        ]);
        if (big) {
          const show = clamp(k / 0.15);
          for (const p of pulp) {
            px.oval(at.x + p.x * show, at.y + p.y * show + 1, p.rx, p.ry, rgb(0xb01f2c));
            px.oval(at.x + p.x * show, at.y + p.y * show, p.rx, p.ry, rgb(0xf86a4e));
            px.oval(at.x + p.x * show - 1, at.y + p.y * show - 1, p.rx * 0.45, p.ry * 0.4, rgb(0xff9b7c));
          }
          for (const s of seeds) {
            const x = at.x + s.x * show, y = at.y + s.y * show + s.slide * inOut((k - 0.3) / 1.8);
            px.oval(x, y, 2.6, 2, rgb(0xf4764f));
            px.line(x, y, x + Math.cos(s.turn) * 1.6, y + Math.sin(s.turn) * 1.3, 0, rgb(0xffe3a1));
            px.set(x, y, rgb(0xffe3a1));
          }
          // The stalk peels off and slides down on its own.
          const sx = at.x - R * 0.12, sy = at.y - R * 0.3 + 26 * inOut((k - 0.35) / 1.9);
          for (const [c, r, dy] of [[0x1f5a38, 1.6, 1], [0x58b368, 1.1, 0]]) {
            for (let i = 0; i < 5; i++) {
              const a = i / 5 * TAU + 0.4;
              px.line(sx, sy + dy, sx + Math.cos(a) * 8 * show, sy + dy + Math.sin(a) * 6 * show, r, rgb(c));
            }
          }
          px.disc(sx, sy, 1.6, rgb(0xa8dc8c));
        }
        // Wet shine near the top left of the core.
        px.oval(at.x - R * 0.36, at.y - R * 0.46 * tall, R * 0.15, R * 0.06, rgb(0xffc2ac));
        px.oval(at.x - R * 0.14, at.y - R * 0.55 * tall, R * 0.05, R * 0.035, rgb(0xffc2ac));
        spray(px, to, bits, k, [0xe8413a, 0xf86a4e, 0xffe3a1]);
        px.dissolve((t - length + 0.5) / 0.5);
      },
    };
  }

  function spray(px, at, bits, k, colors) {
    if (k > 0.9) return;
    for (const b of bits) {
      px.disc(at.x + b.vx * k, at.y + b.vy * k + 150 * k * k, b.r * (1 - k * 0.8), rgb(colors[Math.floor(b.kind * colors.length) % colors.length]));
    }
  }
  /** Decaying jolt for the app underneath, in dp. */
  function jolt(k, length, force) {
    if (k < 0 || k > length) return [0, 0];
    const left = (1 - k / length) * force;
    return [Math.sin(k * 74) * left, Math.cos(k * 91) * left];
  }

  function egg(px0, { from, to, R }, rnd) {
    const big = R > 20, tall = big ? 1.2 : 1;
    const blobs = splash(rnd, R, big ? 11 : 6, big ? 0.5 : 0.4, tall), runs = drips(rnd, R, big ? 8 : 3, tall);
    const bits = chips(rnd, big ? 16 : 5, big ? 130 : 45);
    const stuck = Array.from({ length: big ? 7 : 0 }, () => {
      const a = rnd() * TAU, d = R * (0.35 + rnd() * 0.55);
      return { x: Math.cos(a) * d, y: Math.sin(a) * d * tall, turn: rnd() * TAU, r: 5 + rnd() * 5, slide: 8 + rnd() * 22 };
    });
    const length = HIT + (big ? 2.8 : 1.3);
    const shell = (px, x, y, r, turn) => {
      const p = [0, 0.9, 1.9, 3.6].flatMap((a) => [x + Math.cos(turn + a) * r, y + Math.sin(turn + a) * r]);
      px.poly(p.map((v, i) => i % 2 ? v + 1.6 : v + 0.6), rgb(0xb08a5f));
      px.poly(p, rgb(0xfff1d8));
    };
    return {
      length, hit: HIT,
      shake: big ? (t) => jolt(t - HIT, 0.2, 3) : undefined,
      draw(px, t) {
        const k = t - HIT;
        if (k < 0) return flight(px, 'egg', from, to, t / HIT, big ? 6 : 1);
        const at = { x: to.x, y: to.y + (big ? 8 : 1) * inOut((k - 0.3) / 2) };
        goo(px, at, blobs, runs, k, [
          { c: rgb(0x9fadc9, 235), grow: big ? 1.3 : 0.6, dx: 0, dy: 0.02, k: 1 },
          { c: rgb(0xdfe6f4, 238), grow: 0, dx: 0, dy: 0, k: 1 },
          { c: rgb(0xfbfcff, 242), grow: big ? -1.5 : -0.6, dx: -0.04, dy: -0.06, k: 0.87 },
        ]);
        // The yolk lets go and slides, thinning into a trail behind it.
        const r = R * 0.31 * back(k / 0.2), run = big ? R * 1.05 * inOut((k - 0.45) / 1.9) : R * 0.35 * inOut(k);
        const y = at.y - R * 0.12;
        for (const [c, extra, dx, dy, s] of [[0xc9700f, big ? 1.3 : 0.5, 0, 1, 1], [0xffab1f, 0, 0, 0, 1], [0xffc83f, 0, -0.12, -0.14, 0.74]]) {
          for (let i = 0; i <= 14; i++) {
            const f = i / 14;
            px.disc(at.x + dx * r, y + run * f + dy * (Math.abs(dy) === 1 ? 1 : r), (r * mix(run > 1 ? mix(1, 0.32, clamp(run / R)) : 1, 1, f ** 2)) * s + extra, rgb(c));
          }
        }
        px.oval(at.x - r * 0.42, y + run - r * 0.42, r * 0.24, r * 0.15, rgb(0xfff6cf));
        for (const s of stuck) shell(px, at.x + s.x, at.y + s.y + s.slide * inOut((k - 0.35) / 1.9), s.r * back(k / 0.14), s.turn);
        if (k < 1) for (const b of bits) {
          shell(px, to.x + b.vx * k, to.y + b.vy * k + 190 * k * k, (big ? 2.5 : 1) + b.r * 1.6, b.spin + k * 9);
        }
        px.dissolve((t - length + 0.5) / 0.5);
      },
    };
  }

  function bomb(px0, { from, to, R }, rnd) {
    const big = R > 20, land = 0.5, blow = big ? 1.45 : 0.75, length = blow + (big ? 2.1 : 0.9);
    const body = big ? 27 : 5;
    const heat = [0x2b2a3e, 0x47384c, 0x7d2f3a, 0xc9402c, 0xf2762b, 0xffb02e, 0xffe36b, 0xfffbe0];
    const puffs = Array.from({ length: big ? 84 : 12 }, (_, i) => {
      const a = rnd() * TAU, d = i < 8 ? rnd() * 0.3 : Math.sqrt(rnd()) * 1.32;
      return { x: Math.cos(a) * d * R, y: Math.sin(a) * d * R * 1.4, r: R * (0.17 + rnd() * 0.25), wait: d * 0.11 + rnd() * 0.05, life: 0.55 + rnd() * 0.45, rise: 6 + rnd() * 18 };
    });
    const bits = chips(rnd, big ? 44 : 8, big ? 210 : 60);
    const cracks = big ? Array.from({ length: 11 }, (_, i) => {
      let a = (i + rnd() * 0.6) / 11 * TAU, x = 0, y = 0;
      const lines = [];
      for (let k = 0; k < 6; k++) {
        const step = R * (0.24 + rnd() * 0.2), nx = x + Math.cos(a) * step, ny = y + Math.sin(a) * step * 1.15;
        lines.push([x, y, nx, ny, k / 6]);
        if (k > 0 && rnd() > 0.45) {
          const b = a + (rnd() > 0.5 ? 0.8 : -0.8);
          lines.push([nx, ny, nx + Math.cos(b) * step * 0.8, ny + Math.sin(b) * step * 0.8, (k + 1) / 6]);
        }
        x = nx; y = ny; a += (rnd() - 0.5) * 0.7;
      }
      return lines;
    }).flat() : [];
    return {
      length, hit: blow, still: blow + (big ? 0.3 : 0.2),
      shake: big ? (t) => t < blow ? jolt(t - land, 0.16, 3) : jolt(t - blow, 0.6, 13) : undefined,
      draw(px, t) {
        const k = t - blow;
        if (t < land) return flight(px, 'bomb', from, to, t / land, big ? 3 : 1);
        if (k < 0) {
          // The last beats before it goes: swelling, reddening, fuse burning down.
          const wait = (t - land) / (blow - land), beat = Math.sin(wait ** 1.5 * TAU * 4), hot = beat > 0.35;
          const r = body * (1 + 0.07 * beat * wait + 0.1 * wait) * back((t - land + 0.1) / 0.24), { x, y } = to;
          if (big) for (let ring = 0; ring < 2; ring++) if (hot) {
            for (let i = 0; i < 90; i++) px.set(x + Math.cos(i / 90 * TAU) * (r + 7 + ring * 6), y + Math.sin(i / 90 * TAU) * (r + 7 + ring * 6), rgb(0xf2762b, ring ? 120 : 220));
          }
          const cap = { x: x + r * 0.62, y: y - r * 0.78 }, tip = { x: x + r * 1.15 - r * 0.42 * wait, y: y - r * 1.5 + r * 0.42 * wait };
          px.line(cap.x, cap.y, tip.x, tip.y, big ? 1.8 : 0.5, rgb(0x8a6b55));
          px.line(x + r * 0.5, y - r * 0.6, cap.x, cap.y, big ? 6 : 1.2, rgb(0x4e587f));
          px.disc(x, y, r + (big ? 1.6 : 0.6), rgb(hot ? 0x7a1f27 : 0x10142a));
          px.disc(x, y, r, rgb(hot ? 0xc23a35 : 0x2b3150));
          px.disc(x - r * 0.12, y - r * 0.14, r * 0.8, rgb(hot ? 0xe8584a : 0x3a4268));
          px.oval(x - r * 0.42, y - r * 0.44, r * 0.2, r * 0.14, rgb(0xdfe5ff));
          if (big) px.oval(x - r * 0.6, y - r * 0.12, r * 0.06, r * 0.1, rgb(0x9aa6d6));
          const s = 1 + (Math.floor(t * 24) % 3);
          for (let i = 0; i < 8; i++) {
            const a = i / 8 * TAU + Math.floor(t * 24), d = (big ? 3.5 : 1.2) * (1 + (i % 2)) + s * 0.6;
            px.line(tip.x, tip.y, tip.x + Math.cos(a) * d, tip.y + Math.sin(a) * d, 0, rgb(i % 2 ? 0xffd25d : 0xff8a3d));
          }
          px.disc(tip.x, tip.y, big ? 2 : 0.7, rgb(0xfffbe0));
          return;
        }
        if (big) {
          // Scorch and cracked glass stay behind once the smoke clears.
          const reach = R * 1.3 * out(k / 0.2), y0 = Math.max(0, Math.floor(to.y - reach * 1.1)), y1 = Math.min(px.h - 1, to.y + reach * 1.1);
          for (let y = y0; y <= y1; y++) for (let x = 0; x < px.w; x++) {
            const d = Math.hypot(x - to.x, (y - to.y) / 1.1) / reach;
            if (BAYER[(y & 7) * 8 + (x & 7)] > d * 1.05) px.buf[y * px.w + x] = rgb(d < 0.35 ? 0x100e1b : 0x1d1828, 226);
          }
          const grown = out(k / 0.16);
          for (const [dx, c] of [[1, rgb(0x070912, 170)], [0, rgb(0xeaf2ff, 240)]]) {
            for (const [a, b, x, y, at] of cracks) if (at < grown) px.line(to.x + a + dx, to.y + b + dx, to.x + x + dx, to.y + y + dx, at < 0.3 ? 0.8 : 0, c);
          }
        }
        if (k < 0.1 && big) px.buf.fill(rgb(0xfffbe8, Math.round(235 * (1 - k / 0.16))));
        const live = puffs.map((p) => ({ p, age: (k - p.wait) / p.life })).filter(({ age }) => age >= 0 && age < 1.35)
          .sort((a, b) => b.age - a.age);
        // Rims first, then every core on top, so the puffs boil together instead of reading as balls.
        for (const [size, lift, hotter] of [[1.12, 0, -1], [1, 0, 0], [0.74, 0.16, 1], [0.44, 0.2, 2]]) for (const { p, age } of live) {
          const spread = out(k / 0.3), r = p.r * back(age / 0.3) * (age > 0.8 ? 1 - (age - 0.8) / 0.55 : 1);
          const stage = Math.floor(clamp(7.6 - age * 8.5, 0, 7));
          if (hotter === 2 && stage < 3) continue;
          px.disc(to.x + p.x * spread - r * lift * 0.6, to.y + p.y * spread - p.rise * age - r * lift, r * size, rgb(heat[clamp(stage + hotter, 0, 7)]));
        }
        if (big && k < 0.42) {
          // Shock ring: runs past the edges of the screen.
          const r = R * 2.9 * out(k / 0.42);
          for (let w = 0; w < 4 * (1 - k / 0.42); w++) for (let i = 0; i < 420; i++) {
            px.set(to.x + Math.cos(i / 420 * TAU) * (r - w), to.y + Math.sin(i / 420 * TAU) * (r - w), rgb(0xffe9b0, 210));
          }
        }
        if (k < 1.1) for (const b of bits) {
          const x = to.x + b.vx * k, y = to.y + b.vy * k + 170 * k * k;
          px.line(x, y, x - b.vx * 0.02, y - (b.vy + 340 * k) * 0.02, b.r * 0.5 * (1 - k * 0.6), rgb([0xffe36b, 0xff8a3d, 0x4e587f][Math.floor(b.kind * 3) % 3]));
        }
        px.dissolve((t - length + 0.55) / 0.55);
      },
    };
  }

  function rose(px0, { from, to, R }, rnd) {
    const big = R > 20, length = HIT + (big ? 3 : 1.4);
    const reds = [[0xffc4d3, 0xff8fab, 0xd9517a], [0xffa9bd, 0xf0567f, 0xb12f5c], [0xffe3ea, 0xffb3c7, 0xe27d9c]];
    const petals = Array.from({ length: big ? 96 : 9 }, (_, i) => {
      const burst = i % 3 === 0, a = rnd() * TAU, v = R * (0.5 + rnd() * 1.6);
      return {
        x: burst ? to.x : rnd() * px0.w, y: burst ? to.y : -10 - rnd() * px0.h * 0.95, vx: burst ? Math.cos(a) * v : 0, vy: burst ? Math.sin(a) * v : 0,
        fall: (big ? 1 : 0.25) * (burst ? 40 + rnd() * 40 : 95 + rnd() * 60), sway: 3 + rnd() * 7, phase: rnd() * TAU, size: big ? 3.2 + rnd() * 3.6 : 1.4, tone: reds[Math.floor(rnd() * 3)], burst,
      };
    }).filter((p) => big || p.burst || p.phase > 2);
    const heads = big ? [[-34, 10, 2.5], [34, 10, 2.5], [-18, -18, 2.5], [19, -19, 2.5], [0, 8, 4]] : [[0, 0, 1]];
    return {
      length, hit: HIT,
      draw(px, t) {
        const k = t - HIT;
        if (k < 0) return flight(px, 'rose', from, to, t / HIT, big ? 3 : 1);
        const gone = clamp((k - (big ? 1.3 : 0.7)) / 0.4);
        if (gone < 1) {
          for (const [x, y, s] of heads) {
            const open = back((k - Math.abs(x) / 300) / 0.26);
            if (open > 0) px.sprite('rose', to.x + x * open, to.y + y * open + Math.sin(k * 5 + x) * 1.2, Math.max(0.6, s * open), Math.sin(k * 4 + x) * 0.05 + x * 0.008);
          }
          px.dissolve(gone);
        }
        for (const p of petals) {
          const drag = (1 - Math.exp(-4 * k)) / 4 * 3.2;
          const x = p.x + p.vx * drag + Math.sin(k * 3 + p.phase) * p.sway, y = p.y + p.vy * drag + p.fall * k * (p.burst ? k : 1);
          const flip = Math.cos(k * 4.5 + p.phase), wide = Math.max(0.8, Math.abs(flip) * p.size);
          px.oval(x, y + 1, wide, p.size * 0.72, rgb(p.tone[2]));
          px.oval(x, y, wide, p.size * 0.66, rgb(p.tone[flip > 0 ? 1 : 0]));
          if (wide > 1.8) px.oval(x - wide * 0.3, y - p.size * 0.2, wide * 0.35, p.size * 0.2, rgb(p.tone[0]));
        }
        px.dissolve((t - length + 0.5) / 0.5);
      },
    };
  }

  /** Round head shared by the three moods; every feature is placed in head radii. */
  function head(px, x, y, r, sx, sy, [line, base, dark, light]) {
    px.oval(x, y, r * sx + 1.8, r * sy + 1.8, rgb(line));
    px.oval(x, y, r * sx, r * sy, rgb(dark));
    px.oval(x - r * 0.05, y - r * 0.07, r * sx * 0.94, r * sy * 0.93, rgb(base));
    px.oval(x - r * 0.45 * sx, y - r * 0.56 * sy, r * 0.2, r * 0.11, rgb(light));
  }
  const GOLD = [0x6e3f12, 0xffd25d, 0xeda63a, 0xfff0ba];

  /** A face popping up over its own seat; the large ones land mid-screen instead. */
  function pop(name) {
    return (px0, { to }) => ({
      length: 1.7, hit: 0.15,
      draw(px, t) {
        const s = back(t / 0.22) * (t > 1.45 ? 1 - (t - 1.45) / 0.25 : 1);
        if (s > 0.1) px.sprite(name, to.x, to.y - Math.abs(Math.sin(t * 9)) * 4 * clamp(1.3 - t), s * 1.25, Math.sin(t * 13) * 0.09);
      },
    });
  }

  function laugh(px0, { from, to }, rnd) {
    const r = 43, length = 2.6;
    const words = [[0.19, 0.7, 3], [0.5, 0.73, 3], [0.81, 0.7, 3], [0.17, 0.25, 2], [0.83, 0.25, 2], [0.34, 0.88, 3], [0.68, 0.88, 3]]
      .map(([x, y, s], i) => ({ x: px0.w * x, y: px0.h * y, s, wait: 0.3 + i * 0.13, turn: (rnd() - 0.5) * 0.4 }));
    const drops = Array.from({ length: 34 }, (_, i) => ({ side: i % 2 ? 1 : -1, wait: 0.25 + i * 0.055, vx: 26 + rnd() * 50, vy: -40 - rnd() * 50, r: 1.2 + rnd() * 1.8 }));
    return {
      length, hit: 0.3,
      shake: (t) => t > 0.3 && t < 2 ? [0, Math.max(0, Math.sin((t - 0.3) * TAU * 3.2)) * 2.4] : [0, 0],
      draw(px, t) {
        const enter = back(t / 0.3), beat = Math.sin((t - 0.3) * TAU * 3.2), hop = t > 0.3 ? Math.abs(beat) : 0;
        const x = mix(from.x, to.x, out(t / 0.3)), y = mix(from.y, to.y, out(t / 0.3)) - hop * 9, R = r * Math.max(0.1, enter);
        const sx = 1 + (0.5 - hop) * 0.1, sy = 1 - (0.5 - hop) * 0.12;
        head(px, x, y, R, sx, sy, GOLD);
        if (enter > 0.6) {
          for (const side of [-1, 1]) {
            const ex = x + side * R * 0.42 * sx, ey = y - R * 0.2;
            px.line(ex - R * 0.19, ey + R * 0.09, ex, ey - R * 0.1, 1.9, rgb(0x3a2230));
            px.line(ex, ey - R * 0.1, ex + R * 0.19, ey + R * 0.09, 1.9, rgb(0x3a2230));
            px.oval(x + side * R * 0.68 * sx, y + R * 0.14, R * 0.13, R * 0.07, rgb(0xffa07a));
          }
          const open = R * (0.36 + hop * 0.2), my = y + R * 0.12;
          for (let j = 0; j <= open; j++) {
            const half = R * 0.5 * Math.sqrt(1 - (j / (open + 0.5)) ** 2);
            px.row(Math.round(x - half - 1.6), Math.round(x + half + 1.6), Math.round(my + j + 1), rgb(0x3a2230));
          }
          for (let j = 0; j < open; j++) {
            const half = R * 0.5 * Math.sqrt(1 - (j / open) ** 2);
            px.row(Math.round(x - half), Math.round(x + half), Math.round(my + j), rgb(j < R * 0.12 ? 0xffffff : j > open * 0.62 ? 0xff8fab : 0x8a2f43));
          }
        }
        for (const d of drops) {
          const k = t - d.wait;
          if (k < 0 || k > 0.75 || d.wait > 2) continue;
          const dx = x + d.side * (R * 0.66 + d.vx * k), dy = y - R * 0.12 + d.vy * k + 210 * k * k;
          px.disc(dx, dy, d.r, rgb(0x62bdf5));
          px.set(dx - 0.6, dy - 0.6, rgb(0xe3f5ff));
        }
        for (const o of words) {
          const k = t - o.wait, hopping = Math.abs(Math.sin((t - 0.3) * TAU * 1.6 + o.x)) * 5;
          if (k > 0) px.ha(o.x, o.y - hopping, o.s * back(k / 0.2), o.turn + Math.sin(t * 9 + o.x) * 0.1);
        }
        px.dissolve((t - length + 0.35) / 0.35);
      },
    };
  }

  function cry(px0, { from, to }, rnd) {
    const r = 42, length = 3.5, { w, h } = px0;
    const bubbles = Array.from({ length: 16 }, () => ({ x: rnd() * w, r: 1 + rnd() * 2.4, speed: 16 + rnd() * 28, phase: rnd() * h }));
    return {
      length, hit: 0.3,
      draw(px, t) {
        const enter = back(t / 0.3), R = r * Math.max(0.1, enter), sob = t > 0.3 ? Math.sin(t * 21) * 0.8 : 0;
        const level = h * 0.56 * inOut((t - 0.5) / 1.7) * (1 - inOut((t - 2.75) / 0.7));
        const surface = h - level, wave = (x) => Math.sin(x * 0.11 + t * 5) * 2.4 + Math.sin(x * 0.05 - t * 3.4) * 1.8;
        const x = mix(from.x, to.x, out(t / 0.3)) + sob, y = mix(from.y, to.y, out(t / 0.3)) + (level > 4 ? Math.sin(t * 5) * 1.6 : 0);
        const flowing = t > 0.42 && t < 2.8;
        head(px, x, y, R, 1, 1, GOLD);
        if (enter > 0.6) {
          for (const side of [-1, 1]) {
            const ex = x + side * R * 0.44, ey = y - R * 0.12;
            px.line(ex - side * R * 0.2, ey - R * 0.36, ex + side * R * 0.17, ey - R * 0.22, 1.6, rgb(0x3a2230));
            px.line(ex - R * 0.2, ey, ex, ey + R * 0.08, 1.8, rgb(0x3a2230));
            px.line(ex, ey + R * 0.08, ex + R * 0.2, ey, 1.8, rgb(0x3a2230));
          }
          const gape = R * (0.17 + 0.05 * Math.sin(t * 15));
          px.oval(x, y + R * 0.46, R * 0.29, gape + 1.6, rgb(0x3a2230));
          px.oval(x, y + R * 0.46, R * 0.24, gape, rgb(0x8a2f43));
          px.oval(x, y + R * 0.46 + gape * 0.5, R * 0.16, gape * 0.45, rgb(0xff8fab));
        }
        if (flowing) for (const side of [-1, 1]) {
          const cx = x + side * R * 0.44, top = y + R * 0.02, reach = Math.min(surface + 3, top + (t - 0.42) * 420);
          for (let j = Math.round(top); j < reach; j++) {
            const wide = R * 0.13 + Math.min(4, (j - top) * 0.05) + Math.sin(j * 0.22 - t * 26) * 0.8;
            px.row(Math.round(cx - wide - 1), Math.round(cx + wide + 1), j, rgb(0x2f86cf));
            px.row(Math.round(cx - wide), Math.round(cx + wide), j, rgb(0x62bdf5));
            if (((j - Math.floor(t * 130)) & 15) < 9) px.row(Math.round(cx - wide * 0.4), Math.round(cx - wide * 0.4) + 1, j, rgb(0xd5f0ff));
          }
          if (reach > surface) for (let i = 0; i < 6; i++) {
            const a = (t * 3 + i / 6) % 1;
            px.disc(cx + (i - 2.5) * 5 * a * 1.6, surface - Math.sin(a * Math.PI) * 11, 1.5 * (1 - a) + 0.5, rgb(0xd5f0ff));
          }
        }
        if (level > 1) for (let i = 0; i < w; i++) {
          const top = Math.round(surface + wave(i));
          for (let j = Math.max(0, top); j < h; j++) {
            const deep = (j - top) / (h * 0.5);
            px.buf[j * w + i] = j < top + 2 ? rgb(0xe3f5ff, 245) : BAYER[(j & 7) * 8 + (i & 7)] < deep ? rgb(0x2a6fc0, 226) : rgb(0x459fe6, 218);
          }
        }
        if (level > 12) for (const b of bubbles) {
          const y1 = h - ((b.phase + t * b.speed) % Math.max(1, level - 6));
          px.disc(b.x + Math.sin(t * 4 + b.phase) * 2, y1, b.r, rgb(0x8fd0fa, 235));
          px.set(b.x - 0.7, y1 - 0.7, rgb(0xffffff));
        }
        px.dissolve((t - length + 0.25) / 0.25);
      },
    };
  }

  function praise(px0, { from, to }, rnd) {
    const length = 2.4, slam = 0.3;
    const stars = Array.from({ length: 22 }, (_, i) => {
      const a = (i + rnd() * 0.6) / 22 * TAU;
      return { x: Math.cos(a), y: Math.sin(a), d: 20 + rnd() * 62, r: 2 + rnd() * 3.4, wait: rnd() * 0.14, c: [0xffd25d, 0x8de7c5, 0xc8c0ff][i % 3] };
    });
    return {
      length, hit: slam,
      shake: (t) => jolt(t - slam, 0.3, 6),
      draw(px, t) {
        const k = t - slam, leave = clamp((t - length + 0.35) / 0.35);
        if (k > 0) {
          const reach = 150 * out(k / 0.35), turn = k * 0.35;
          for (let i = 0; i < 12; i++) {
            const a = i / 12 * TAU + turn, b = a + TAU / 34;
            px.poly([to.x, to.y, to.x + Math.cos(a) * reach, to.y + Math.sin(a) * reach, to.x + Math.cos(b) * reach, to.y + Math.sin(b) * reach], rgb(i % 2 ? 0xffd25d : 0xffe9a8, 226));
          }
          // Keep the rays airy: only the burst itself is solid.
          for (let y = 0; y < px.h; y++) for (let x = 0; x < px.w; x++) {
            const d = Math.hypot(x - to.x, y - to.y) / 138;
            if (d > 0.42 && BAYER[(y & 7) * 8 + (x & 7)] < (d - 0.42) * 1.5) px.buf[y * px.w + x] = 0;
          }
          px.disc(to.x, to.y, 54 * back(k / 0.2), rgb(0x9f6c27));
          px.disc(to.x, to.y, 52 * back(k / 0.2), rgb(0xffd25d));
          px.disc(to.x, to.y, 45 * back(k / 0.2), rgb(0xfff0ba));
        }
        const s = k < 0 ? mix(10, 5, clamp(t / slam) ** 2) : 5 * (1 + 0.16 * Math.sin(Math.min(k, 0.3) / 0.3 * Math.PI));
        const tilt = k < 0 ? -0.5 * (1 - t / slam) : -0.12 * Math.sin(k * 7) * Math.exp(-k * 1.6);
        px.sprite('praise', to.x + 1, to.y, s, tilt);
        if (k > 0) for (const p of stars) {
          const f = out((k - p.wait) / 0.7), x = to.x + p.x * (48 + p.d * f), y = to.y + p.y * (48 + p.d * f * 1.5), r = p.r * (1 - clamp((k - 1.1) / 0.7));
          if (f <= 0 || r < 0.6) continue;
          for (const [o, c] of [[1, 0x2a1c33], [0, p.c]]) {
            px.poly([x, y - r * 1.7 - o, x + r * 0.6 + o, y, x, y + r * 1.7 + o, x - r * 0.6 - o, y], rgb(c));
            px.poly([x - r * 1.7 - o, y, x, y - r * 0.6 - o, x + r * 1.7 + o, y, x, y + r * 0.6 + o], rgb(c));
          }
        }
        px.dissolve(leave);
      },
    };
  }

  function angry(px0, { from, to }, rnd) {
    const r = 41, length = 2.8, { w, h } = px0;
    const ramp = [0, 0x2c1526, 0x4d1a2c, 0x76202f, 0xa32c2d, 0xc9402c, 0xe85a2a, 0xf8812f, 0xffa935, 0xffcf52, 0xffeb98, 0xfffbe0].map((c) => c ? rgb(c, 236) : 0);
    // The classic fire automaton: each cell copies a cooler version of the one below it.
    const rows = Math.round(h * 0.62), fire = new Float32Array(w * rows);
    let ticks = 0;
    const burn = (seconds) => {
      for (const until = Math.floor(seconds * 130); ticks < until; ticks++) {
        const lit = ticks < 235 ? 11.9 : Math.max(0, 11.9 - (ticks - 235) * 0.16), time = ticks / 60;
        for (let x = 0; x < w; x++) {
          const tongue = 0.74 + 0.26 * Math.sin(x * 0.16 + time * 2.3) * Math.sin(x * 0.071 - time * 1.7 + 1);
          fire[(rows - 1) * w + x] = lit * tongue * (0.86 + rnd() * 0.14);
        }
        for (let y = 0; y < rows - 1; y++) for (let x = 0; x < w; x++) {
          const drift = clamp(x + Math.floor(rnd() * 3) - 1, 0, w - 1);
          fire[y * w + x] = Math.max(0, fire[(y + 1) * w + drift] - rnd() * 0.2);
        }
      }
    };
    return {
      length, hit: 0.3,
      shake: (t) => t > 0.5 && t < 2 ? [Math.sin(t * 70) * 1.8, 0] : [0, 0],
      draw(px, t) {
        const enter = back(t / 0.3), rage = inOut((t - 0.3) / 0.6), R = r * Math.max(0.1, enter) * (1 + rage * 0.12);
        const x = mix(from.x, to.x, out(t / 0.3)) + (rage > 0.2 ? Math.sin(t * 68) * 1.4 : 0), y = mix(from.y, to.y, out(t / 0.3));
        const red = rage > 0.66 ? [0x55121c, 0xe8432f, 0xb92a2b, 0xff9d7c] : rage > 0.3 ? [0x6b2114, 0xf57a3c, 0xd0532b, 0xffc79a] : GOLD;
        burn(Math.max(0, t - 0.25));
        for (let j = 0; j < rows; j++) for (let i = 0; i < w; i++) {
          const c = ramp[Math.floor(fire[j * w + i])];
          if (c) px.buf[(h - rows + j) * w + i] = c;
        }
        // Two puffs of steam from the ears once it boils over.
        if (rage > 0.7) for (const side of [-1, 1]) for (let i = 0; i < 4; i++) {
          const a = (t * 1.7 + i / 4) % 1;
          px.disc(x + side * (R + 2 + a * 24), y - R * 0.2 - a * 12, 2.2 + a * 5 * (1 - a * 0.5), rgb(a < 0.5 ? 0xf0eefa : 0xb9c1dc));
        }
        head(px, x, y, R, 1, 1, red);
        if (enter > 0.6) {
          for (const side of [-1, 1]) {
            px.oval(x + side * R * 0.42, y - R * 0.05, R * 0.17, R * 0.17, rgb(0xffffff));
            px.oval(x + side * R * 0.36, y - R * 0.01, R * 0.08, R * 0.1, rgb(0x3a1420));
            px.line(x + side * R * 0.68, y - R * 0.42, x + side * R * 0.17, y - R * 0.16, R * 0.075, rgb(0x3a1420));
          }
          const mw = R * 0.42, mh = R * 0.15, my = y + R * 0.46;
          px.rect(x - mw - 2, my - mh - 2, mw * 2 + 4, mh * 2 + 4, rgb(0x3a1420));
          px.rect(x - mw, my - mh, mw * 2, mh * 2, rgb(0xffffff));
          px.rect(x - mw, my - 0.5, mw * 2, 1, rgb(0x3a1420));
          for (let i = -2; i <= 2; i++) px.rect(x + i * mw * 0.4, my - mh, 1, mh * 2, rgb(0x3a1420));
        }
        px.dissolve((t - length + 0.4) / 0.4);
      },
    };
  }

  /** Half the width of a sole at each point from toe to heel, in sole lengths. */
  const SOLE = Array.from({ length: 101 }, (_, i) => {
    const v = i / 100 - 0.5;
    let half = 0;
    for (let k = 0; k <= 24; k++) {
      const s = mix(-0.315, 0.36, k / 24);
      const r = s < 0.06 ? mix(0.185, 0.128, inOut((s + 0.24) / 0.3)) : mix(0.128, 0.14, inOut((s - 0.06) / 0.24));
      half = Math.max(half, Math.sqrt(Math.max(0, r * r - (v - s) ** 2)));
    }
    return half;
  });
  /** Stamps a sole; [paint] picks a colour from the distance to the edge and whether this is a tread groove. */
  function sole(px, x, y, size, turn, paint) {
    const cos = Math.cos(turn), sin = Math.sin(turn), reach = Math.ceil(size * 0.54);
    const x0 = Math.max(0, Math.round(x - reach)), x1 = Math.min(px.w - 1, Math.round(x + reach));
    const y0 = Math.max(0, Math.round(y - reach)), y1 = Math.min(px.h - 1, Math.round(y + reach));
    for (let j = y0; j <= y1; j++) for (let i = x0; i <= x1; i++) {
      const u = (i - x) * cos + (j - y) * sin, v = -(i - x) * sin + (j - y) * cos;
      const at = Math.round((v / size + 0.5) * 100);
      if (at < 0 || at > 100) continue;
      const edge = SOLE[at] * size - Math.abs(u);
      if (edge < 0) continue;
      const zig = Math.abs((((u + 400) % 12) - 6)), groove = edge > size * 0.035 && ((v + zig * 0.8 + 400) % 9) < 3.4;
      const c = paint(edge, groove, i, j);
      if (c) px.buf[j * px.w + i] = c;
    }
  }
  /** The three plugs under a flip-flop, where its strap comes through. */
  function plugs(px, x, y, size, turn) {
    const cos = Math.cos(turn), sin = Math.sin(turn);
    for (const [u, v] of [[0.02, -0.31], [-0.1, -0.05], [0.1, -0.05]]) {
      const cx = x + (u * cos - v * sin) * size, cy = y + (u * sin + v * cos) * size;
      px.disc(cx, cy, size * 0.036, rgb(0x1d2b5c));
      px.disc(cx, cy, size * 0.027, rgb(0xff8fab));
      px.disc(cx - 0.7, cy - 0.7, size * 0.011, rgb(0xffdbe5));
    }
  }
  /** Comic impact spikes around a hit. */
  function spikes(px, x, y, inner, outer, count, turn, color) {
    for (let i = 0; i < count; i++) {
      const a = i / count * TAU + turn, w = Math.min(0.2, 3.4 / inner), far = outer * (i % 2 ? 1 : 0.8);
      px.poly([x + Math.cos(a - w) * inner, y + Math.sin(a - w) * inner, x + Math.cos(a + w) * inner, y + Math.sin(a + w) * inner,
        x + Math.cos(a) * far, y + Math.sin(a) * far], rgb(color));
    }
  }

  /** Three slaps, each leaving its red print, before the slipper slides off the glass. */
  function slipper(px0, { from, to, R }, rnd) {
    if (R <= 20) return {
      length: HIT + 1.2, hit: HIT,
      draw(px, t) {
        const k = t - HIT;
        if (k < 0) return flight(px, 'slipper', from, to, t / HIT, 1);
        const beat = (k % 0.24) / 0.24, fall = Math.max(0, k - 0.72);
        if (!fall && beat < 0.5) spikes(px, to.x, to.y, 9, 14, 10, Math.floor(k / 0.24), 0xffd25d);
        px.sprite('slipper', to.x + fall * 14, to.y + 260 * fall * fall, fall ? 1 : 1 + 0.5 * beat, (Math.floor(k / 0.24) % 2 ? 0.4 : -0.4) + fall * 5);
        px.dissolve((t - this.length + 0.25) / 0.25);
      },
    };
    const { w, h } = px0, beat = 0.36, size = w * 1.18;
    const slaps = [[0.31, 0.36, -0.4], [0.69, 0.47, 0.36], [0.45, 0.62, -0.16]].map(([x, y, turn], i) => ({ x: w * x, y: h * y, turn: turn + (rnd() - 0.5) * 0.12, at: HIT + i * beat }));
    const last = slaps[2], length = last.at + 1.9;
    const underside = (edge, groove) => rgb(edge < 1.8 ? 0x1d2b5c : edge < 5 ? 0x3f6fd0 : groove ? 0x2f5bb5 : 0x62a8f5);
    const print = (edge, groove, x, y) => {
      const ink = groove ? 0.95 : edge < 3.5 ? 0.9 : 0.5;
      return BAYER[(y & 7) * 8 + (x & 7)] < ink ? rgb(groove ? 0xc22a3a : edge < 3.5 ? 0xd93a45 : 0xf76d6d, 236) : 0;
    };
    return {
      length, hit: HIT, still: last.at + 0.1,
      shake(t) {
        const s = slaps.findLast((slap) => t >= slap.at);
        return s ? jolt(t - s.at, 0.22, 8) : [0, 0];
      },
      draw(px, t) {
        const shoe = (...at) => { sole(px, ...at, underside); plugs(px, ...at); };
        for (const s of slaps) if (t >= s.at) sole(px, s.x, s.y, size, s.turn, print);
        if (t < HIT) return flight(px, 'slipper', from, slaps[0], t / HIT, 6.5);
        const n = slaps.findLastIndex((slap) => t >= slap.at), s = slaps[n], k = t - s.at;
        if (k < 0.16) spikes(px, s.x, s.y, size * 0.3, size * (0.52 + k), 14, n, k < 0.08 ? 0xffffff : 0xffd25d);
        if (n < 2) {
          // Lifts, swings across and comes down again on the next beat.
          const f = inOut((k - 0.1) / (beat - 0.1)), next = slaps[n + 1];
          shoe(mix(s.x, next.x, f), mix(s.y, next.y, f), size * (1 + 0.42 * Math.sin(f * Math.PI)), mix(s.turn, next.turn, f));
        } else {
          const slide = Math.max(0, k - 0.4);
          if (slide < 1) shoe(s.x + slide * 12, s.y + 22 * inOut(slide / 0.3) + 420 * slide ** 2.6, size, s.turn - slide * 0.5);
        }
        px.dissolve((t - length + 0.5) / 0.5);
      },
    };
  }

  /** The bucket tips over the top of the screen; afterwards the glass stays beaded. */
  function bucket(px0, { from, to, R }, rnd) {
    const big = R > 20, { w, h } = px0;
    const at = big ? { x: w * 0.5, y: h * 0.15 } : { x: to.x - 5, y: to.y - 9 }, size = big ? 4.4 : 1;
    const pour = HIT + 0.2, length = big ? 3.5 : 1.9;
    if (!big) {
      const drops = Array.from({ length: 26 }, (_, i) => ({ wait: 0.1 + i * 0.022, x: 5 + rnd() * 9, vx: (rnd() - 0.4) * 16, r: 0.8 + rnd() * 1.4, c: i % 3 ? 0x62bdf5 : 0xbfe6ff }));
      return {
        length, hit: HIT,
        draw(px, t) {
          const k = t - HIT;
          if (k < 0) return flight(px, 'bucket', from, at, t / HIT, 1);
          for (const d of drops) {
            const q = k - d.wait;
            if (q > 0 && q < 0.6) px.disc(at.x + d.x + d.vx * q, at.y + 4 + 40 * q + 110 * q * q, d.r, rgb(d.c));
          }
          px.sprite('bucket', at.x, at.y, 1, 2.1 * inOut(k / 0.25));
          px.dissolve((k - 0.95) / 0.3);
        },
      };
    }
    // Streams a few columns wide, each with its own shade and pace.
    const lane = new Float32Array(w), late = new Float32Array(w);
    for (let x = 0; x < w;) {
      const wide = 2 + Math.floor(rnd() * 5), shade = rnd(), lag = rnd() * 0.07;
      for (let i = 0; i < wide && x < w; i++, x++) { lane[x] = shade; late[x] = lag; }
    }
    const beads = Array.from({ length: 58 }, () => ({ x: rnd() * w, y: h * (0.1 + rnd() * 0.85), r: 1.2 + rnd() ** 2 * 4.6, wait: rnd() * 0.7 }));
    const foam = Array.from({ length: 30 }, () => ({ x: rnd() * w, wait: 0.42 + rnd() * 0.5, up: 10 + rnd() * 34, r: 1.5 + rnd() * 4 }));
    const drop = (q) => 150 * q + 620 * q * q;
    return {
      length, hit: pour + 0.1, still: pour + 0.5,
      shake: (t) => t > pour + 0.3 && t < pour + 1 ? jolt(t - pour - 0.3, 0.7, 4) : [0, 0],
      draw(px, t) {
        if (t < HIT) return flight(px, 'bucket', from, at, t / HIT, size);
        const k = t - pour, lip = at.y + 14;
        for (const b of beads) {
          const q = k - 0.95 - b.wait * 0.3;
          if (q < 0) continue;
          const run = b.r > 2.6 ? (b.r - 2) * 9 * inOut((q - b.wait) / 1.4) : 0, r = b.r * back(q / 0.16), y = b.y + run;
          if (run > 2) px.rect(b.x - 0.5, b.y, 1.6, run, rgb(0xbfe6ff, 120));
          px.oval(b.x, y + 0.6, r + 0.7, r * 1.15 + 0.7, rgb(0x2f86cf, 200));
          px.oval(b.x, y, r, r * 1.1, rgb(0x8fd0fa, 205));
          if (r > 1.6) px.oval(b.x - r * 0.3, y - r * 0.4, r * 0.32, r * 0.26, rgb(0xffffff));
        }
        if (k > 0) for (let x = 0; x < w; x++) {
          const side = Math.abs(x - at.x) / (w / 2), q = k - side * 0.15 - late[x];
          if (q <= 0) continue;
          const top = lip + side * side * 40, head = Math.min(h, top + drop(q)), tail = q > 0.72 ? top + drop(q - 0.72) : top;
          for (let y = Math.max(0, Math.round(tail)); y < head; y++) {
            const run = (((y - k * 520 + lane[x] * 230) % 84) + 84) % 84;
            const c = head - y < 5 && head < h ? 0xffffff : q > 0.72 && y - tail < 4 ? 0xe3f5ff
              : run < 9 + lane[x] * 20 ? 0xbfe6ff : lane[x] < 0.32 ? 0x2f86cf : lane[x] < 0.7 ? 0x459fe6 : 0x62bdf5;
            px.buf[y * w + x] = rgb(c, 236);
          }
        }
        for (const f of foam) {
          const q = (k - f.wait) / 0.6;
          if (q > 0 && q < 1) px.disc(f.x, h - Math.sin(q * Math.PI) * f.up, f.r * (1 - q * 0.6), rgb(q < 0.5 ? 0xffffff : 0xbfe6ff));
        }
        const away = inOut((k - 0.85) / 0.35);
        if (away < 1) px.sprite('bucket', at.x + Math.sin(t * 40) * (k > 0 && k < 0.7 ? 0.8 : 0), at.y - away * 90, size, 2.75 * inOut((t - HIT) / 0.26));
        px.dissolve((t - length + 0.5) / 0.5);
      },
    };
  }

  /** Packed snow in the middle, then frost ferns closing in from the edges. */
  function snow(px0, { from, to, R }, rnd) {
    const big = R > 20, { w, h } = px0, length = HIT + (big ? 3 : 1.3);
    const blobs = [{ x: 0, y: 0, r: R * 0.62 }];
    for (let i = 0; i < 17; i++) {
      const a = (i + rnd() * 0.7) / 17 * TAU, d = R * (0.55 + rnd() * 0.3);
      blobs.push({ x: Math.cos(a) * d, y: Math.sin(a) * d * 1.08, r: R * (0.13 + rnd() * 0.17) });
      const far = R * (1.02 + rnd() ** 2 * 0.75), b = a + rnd() * 0.3;
      blobs.push({ x: Math.cos(b) * far, y: Math.sin(b) * far * 1.08, r: R * (0.03 + rnd() * 0.07) });
    }
    const bits = chips(rnd, big ? 60 : 10, big ? 150 : 45);
    const lumps = Array.from({ length: big ? 16 : 0 }, () => {
      const a = rnd() * TAU, d = Math.sqrt(rnd()) * R * 0.55;
      return { x: Math.cos(a) * d, y: Math.sin(a) * d, r: 2.5 + rnd() * 5, fall: rnd() };
    });
    const ferns = [], rough = Float32Array.from({ length: 36 * 72 }, () => rnd());
    if (big) for (let i = 0; i < 26; i++) {
      const edge = i % 4, along = (Math.floor(i / 4) + rnd() * 0.8) / 6.5;
      const x = edge === 0 ? along * w : edge === 1 ? w : edge === 2 ? along * w : 0, y = edge === 0 ? 0 : edge === 2 ? h : along * h;
      const a = Math.atan2(h * 0.45 - y, w / 2 - x) + (rnd() - 0.5) * 0.9, len = 26 + rnd() * 32;
      ferns.push([x, y, x + Math.cos(a) * len, y + Math.sin(a) * len, 0, 1]);
      for (let d = 5; d < len - 3; d += 4) for (const side of [-1, 1]) {
        const b = a + side * 0.95, twig = (len - d) * 0.32 + 1.5, bx = x + Math.cos(a) * d, by = y + Math.sin(a) * d;
        ferns.push([bx, by, bx + Math.cos(b) * twig, by + Math.sin(b) * twig, d / len, 0]);
      }
    }
    const flakes = Array.from({ length: big ? 34 : 0 }, () => ({ x: rnd() * w, y: rnd() * h, v: 14 + rnd() * 26, sway: 2 + rnd() * 5, phase: rnd() * TAU, star: rnd() > 0.55 }));
    return {
      length, hit: HIT, still: HIT + 1.5,
      shake: big ? (t) => jolt(t - HIT, 0.24, 5) : undefined,
      draw(px, t) {
        const k = t - HIT;
        if (k < 0) return flight(px, 'snow', from, to, t / HIT, big ? 6 : 1);
        if (big) {
          const grow = inOut((k - 0.12) / 1.2);
          if (grow > 0) {
            for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
              const edge = Math.min(x, w - 1 - x, y * 0.85, (h - 1 - y) * 0.85) / (w * 0.34);
              if (edge > 1.1) continue;
              const v = grow * 1.05 - edge - rough[(y >> 2) * 36 + (x >> 2)] * 0.3;
              if (v > BAYER[(y & 7) * 8 + (x & 7)] * 0.9) px.buf[y * w + x] = rgb(v > 0.55 ? 0xf4faff : v > 0.3 ? 0xd3e8fc : 0xa9cdf0, 232);
            }
            for (const [x0, y0, x1, y1, start, stem] of ferns) {
              const f = clamp((grow - start * 0.75) / 0.25);
              if (f > 0) px.line(x0, y0, mix(x0, x1, stem ? grow : f), mix(y0, y1, stem ? grow : f), 0, rgb(0xffffff));
            }
          }
        }
        goo(px, { x: to.x, y: to.y + (big ? 5 * inOut((k - 0.5) / 2) : 0) }, blobs, [], k, [
          { c: rgb(0x6f9fd2), grow: big ? 1.4 : 0.6, dx: 0, dy: 0.03, k: 1 },
          { c: rgb(0xc6def6), grow: 0, dx: 0, dy: 0, k: 1 },
          { c: rgb(0xffffff), grow: big ? -1.4 : -0.6, dx: -0.06, dy: -0.09, k: 0.86 },
        ]);
        for (const l of lumps) {
          const slide = l.fall > 0.45 ? 200 * Math.max(0, k - 0.5 - l.fall * 0.9) ** 2 : 0, x = to.x + l.x, y = to.y + l.y + slide, r = l.r * back(k / 0.15);
          px.disc(x + 0.8, y + 1.2, r, rgb(0x9cc4ec));
          px.disc(x, y, r * 0.92, rgb(slide ? 0xf4faff : 0xe6f2fe));
        }
        spray(px, to, bits, k, [0xffffff, 0xd3e8fc, 0xffffff]);
        for (const f of flakes) {
          const x = f.x + Math.sin(k * 2 + f.phase) * f.sway, y = (f.y + f.v * k) % h;
          px.set(x, y, rgb(0xffffff));
          if (f.star) for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) px.set(x + dx, y + dy, rgb(0xe6f2fe));
        }
        px.dissolve((t - length + 0.5) / 0.5);
      },
    };
  }

  /** One beer mug, tilted by [turn]; [side] is where the handle goes. */
  function mug(px, x, y, turn, side, wobble) {
    const cos = Math.cos(turn), sin = Math.sin(turn);
    const at = (u, v) => [x + u * cos - v * sin, y + u * sin + v * cos];
    const quad = (u0, u1, v0, u2, u3, v1, c) => px.poly([...at(u0, v0), ...at(u1, v0), ...at(u3, v1), ...at(u2, v1)], rgb(c));
    for (const [r, c] of [[4.6, 0x2a1c33], [3, 0xd5e6fb]]) for (let i = 0; i <= 26; i++) {
      const a = mix(-1.35, 1.35, i / 26);
      px.disc(...at(side * (20 + Math.cos(a) * 14), 1 + Math.sin(a) * 15), r, rgb(c));
    }
    quad(-24, 24, -27, -22, 22, 31, 0x2a1c33);
    quad(-22.4, 22.4, -26, -20.4, 20.4, 29.4, 0xd5e6fb);
    quad(-19, 19, -22, -17.4, 17.4, 24, 0xf0a52c);
    quad(-19, 13, -22, -17.4, 11.6, 24, 0xffc53d);
    quad(-15.5, -11, -20, -14.4, -10.4, 21, 0xffeb98);
    for (const u of [-3, 5]) quad(u, u + 1.6, -18, u, u + 1.6, 21, 0xf0a52c);
    for (const [dy, c] of [[2, 0xb9c1dc], [0, 0xffffff]]) {
      for (let i = 0; i < 7; i++) px.disc(...at(-20 + i * 6.7, -27 + dy + (i % 2 ? -4 : 0) + Math.sin(wobble + i) * 1.1), 7 + (i % 3), rgb(c));
    }
    px.disc(...at(-side * 13, -18), 4.4, rgb(0xffffff));
    px.disc(...at(-side * 13, -12), 3.2, rgb(0xffffff));
  }
  function cheers(px0, { to }, rnd) {
    const { w, h } = px0, clinks = [0.46, 1.02], length = 2.7;
    const bubbles = Array.from({ length: 60 }, () => ({ x: rnd() * w, y: rnd() * h, v: 45 + rnd() * 80, r: 1 + rnd() * 2.8, phase: rnd() * TAU }));
    const spill = clinks.map(() => Array.from({ length: 34 }, (_, i) => ({ vx: (rnd() - 0.5) * 150, vy: -70 - rnd() * 130, r: 1.4 + rnd() * 3.2, c: i % 3 ? 0xffffff : 0xffc53d })));
    return {
      length, hit: clinks[0], still: clinks[0] + 0.08,
      shake: (t) => jolt(t - (t >= clinks[1] ? clinks[1] : clinks[0]), 0.2, 5),
      draw(px, t) {
        const show = clamp((t - 0.2) / 0.5);
        for (const b of bubbles) {
          const y = (((b.y - b.v * t) % h) + h) % h, x = b.x + Math.sin(t * 4 + b.phase) * 2;
          if (y < h * (1 - show)) continue;
          px.disc(x, y, b.r + 0.7, rgb(0xe89f35, 225));
          px.disc(x, y, b.r * 0.8, rgb(0xffd25d, 225));
          px.set(x - b.r * 0.4, y - b.r * 0.4, rgb(0xfffbe0));
        }
        const apart = t < clinks[0] ? 86 * (1 - (t / clinks[0]) ** 2) : t < clinks[1] ? 17 * Math.sin((t - clinks[0]) / (clinks[1] - clinks[0]) * Math.PI) : 5 * out((t - clinks[1]) / 0.3);
        const lean = 0.2 - Math.min(0.2, apart * 0.012), lift = Math.sin(t * 6) * (t > clinks[1] ? 1.6 : 0);
        const hitAt = { x: w / 2, y: to.y - 24 };
        const since = t - (t >= clinks[1] ? clinks[1] : clinks[0]);
        if (since >= 0 && since < 0.24) spikes(px, hitAt.x, hitAt.y, 15, 20 + 62 * out(since / 0.12), 14, t >= clinks[1] ? 0.2 : 0, since < 0.1 ? 0xffffff : 0xffd25d);
        mug(px, w / 2 - 23.5 - apart, to.y + lift, lean, -1, t * 9);
        mug(px, w / 2 + 23.5 + apart, to.y - lift, -lean, 1, t * 9 + 2);
        if (since >= 0 && since < 0.1) px.disc(hitAt.x, hitAt.y, 9 * (1 - since / 0.1) + 2, rgb(0xffffff));
        spill.forEach((drops, i) => {
          const k = t - clinks[i];
          if (k < 0 || k > 1.2) return;
          for (const d of drops) px.disc(hitAt.x + d.vx * k, hitAt.y - 6 + d.vy * k + 260 * k * k, d.r * (1 - k * 0.5), rgb(d.c));
        });
        px.dissolve((t - length + 0.4) / 0.4);
      },
    };
  }
  /** A friendly thing handed over: it lands on the seat and gives a little hop. */
  function gift(name) {
    return (px0, { from, to }) => ({
      length: HIT + 1.3, hit: HIT,
      draw(px, t) {
        const k = t - HIT;
        if (k < 0) return flight(px, name, from, to, t / HIT, 1);
        px.sprite(name, to.x, to.y - Math.abs(Math.sin(k * 8)) * 4 * clamp(1 - k), 1.15, Math.sin(k * 11) * 0.12 * clamp(1.1 - k));
        px.dissolve((k - 1.05) / 0.25);
      },
    });
  }

  /** thrown: lands on the other player. Otherwise it is how the sender feels. y is where a large one lands. */
  const LINES = {
    tomato: { label: '扔番茄', thrown: true, large: tomato, small: tomato },
    egg: { label: '扔鸡蛋', thrown: true, large: egg, small: egg, reach: 0.46 },
    bomb: { label: '扔炸弹', thrown: true, large: bomb, small: bomb },
    slipper: { label: '扔拖鞋', thrown: true, large: slipper, small: slipper },
    bucket: { label: '泼水', thrown: true, large: bucket, small: bucket },
    snow: { label: '扔雪球', thrown: true, large: snow, small: snow },
    rose: { label: '送花', thrown: true, large: rose, small: rose },
    cheers: { label: '干杯', thrown: true, large: cheers, small: gift('cheers'), y: 0.45 },
    laugh: { label: '大笑', large: laugh, small: pop('laugh') },
    cry: { label: '大哭', large: cry, small: pop('cry'), y: 0.33 },
    angry: { label: '生气', large: angry, small: pop('angry'), y: 0.4 },
    praise: { label: '点赞', large: praise, small: pop('praise') },
  };

  /** [from] and [to] are in cells. Large effects choose their own landing point. */
  function create(name, px, { from, to, large, seed = Date.now() & 0xffff }) {
    const line = LINES[name], rnd = random(seed + 1);
    rnd();
    if (!large) return line.small(px, { from, to, R: 9 }, rnd);
    return line.large(px, { from, to: { x: px.w / 2, y: px.h * (line.y ?? 0.42) }, R: px.w * (line.reach ?? 0.42) }, rnd);
  }

  window.Reactions = { LINES, Pixels, SPRITES, create };
})();
