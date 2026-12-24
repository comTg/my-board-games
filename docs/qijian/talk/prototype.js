/* Two phones sharing one game, so every line can be seen from both ends. No network is used. */
(() => {
  'use strict';
  const { LINES, Pixels, SPRITES, create } = window.Reactions;
  const CELL = 3, COOLDOWN = 3000, WORDS_SHOWN = 4000;
  const WORDS = ['你好呀', '该你啦', '让我想想', '这招真妙', '手下留情', '哎呀失误', '打得漂亮', '再来一局'];
  const still = matchMedia('(prefers-reduced-motion: reduce)');
  const N = 15, X0 = 0.09, STEP = (0.952 - 0.09) / 14;
  const at = (col, row) => (row - 1) * N + col.charCodeAt(0) - 65;
  const name = (i) => `${String.fromCharCode(65 + i % N)}${Math.floor(i / N) + 1}`;

  const game = { stones: new Map(), last: null, turn: 1, pick: null, won: 0 };
  [['H', 8], ['I', 8], ['H', 7], ['H', 9], ['G', 9], ['I', 7], ['F', 10], ['E', 11], ['I', 6], ['J', 6], ['G', 8], ['F', 8]]
    .forEach(([c, r], i) => { game.stones.set(at(c, r), i % 2 + 1); game.last = at(c, r); });

  function five(i) {
    const side = game.stones.get(i), x = i % N, y = Math.floor(i / N);
    return [[1, 0], [0, 1], [1, 1], [1, -1]].some(([dx, dy]) => {
      let run = 1;
      for (const s of [-1, 1]) for (let k = 1; ; k++) {
        const u = x + dx * s * k, v = y + dy * s * k;
        if (u < 0 || v < 0 || u >= N || v >= N || game.stones.get(v * N + u) !== side) break;
        run++;
      }
      return run >= 5;
    });
  }
  function play() {
    if (game.pick === null || game.won) return;
    game.stones.set(game.pick, game.turn);
    game.last = game.pick;
    if (five(game.pick)) game.won = game.turn;
    game.turn = 3 - game.turn;
    game.pick = null;
    phones.forEach((phone) => phone.paint());
  }

  const icon = (d) => `<span class="panel"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="${d}"/></svg></span>`;
  const grid = `<svg viewBox="0 0 100 100" aria-hidden="true">
    <path fill="none" stroke="#8a6748" stroke-width=".22" d="${Array.from({ length: N }, (_, i) => {
      const p = (X0 + STEP * i) * 100;
      return `M${p} 9V95.2M9 ${p}H95.2`;
    }).join('')}"/>
    <g fill="#61432e" font-size="2.6" font-weight="700" text-anchor="middle">${Array.from({ length: N }, (_, i) => {
      const p = (X0 + STEP * i) * 100;
      return `<text x="${p}" y="5.2">${String.fromCharCode(65 + i)}</text><text x="3.8" y="${p + 0.9}">${i + 1}</text>`;
    }).join('')}</g></svg>`;

  class Phone {
    constructor(me, title) {
      this.me = me;
      this.big = true;
      this.readyAt = 0;
      const root = this.root = document.createElement('section');
      root.className = 'seat-of';
      root.innerHTML = `<h2>${title}</h2><div class="phone"><div class="screen">
        <div class="app">
          <header class="bar">
            <button class="icon" aria-label="返回">${icon('M14 6 8 12l6 6')}</button><strong>五子棋</strong>
            <div class="end"><button class="icon talk" aria-label="互动" aria-expanded="false">${icon('M4 5h16v11h-8l-4 4v-4H4zM9 10.5h.01M15 10.5h.01')}</button>
            <button class="icon more" aria-label="棋局操作" aria-expanded="false">${icon('M5 12h.01M12 12h.01M19 12h.01')}</button></div>
          </header>
          <div class="match">
            <div class="seats">${[1, 2].map((side) => `<div class="seat panel" data-side="${side}"><span class="stone s${side}"></span>
              <div><b>${side === me ? '你' : '对手'} · ${side === 1 ? '黑' : '白'}棋</b><small></small></div></div>`).join('<i>VS</i>')}</div>
            <div class="turn"><b role="status"></b><small>已连接</small></div>
            <div class="board">${grid}<div class="stones"></div></div>
            <p class="hint"></p>
            <div class="keys"><button class="key ghost">认输</button><button class="key confirm"></button></div>
          </div>
          <div class="tray" hidden>${Object.entries(LINES).map(([id, line]) => `<button class="tile panel" data-line="${id}" aria-label="${line.label}"><canvas width="16" height="16"></canvas></button>`).join('')
            }${WORDS.map((text) => `<button class="words panel">${text}</button>`).join('')}</div>
        </div>
        <canvas class="fx near" width="130" height="281"></canvas>
        <div class="menu panel" hidden><label>好友的大动画<input type="checkbox" checked></label></div>
        <canvas class="fx full" width="130" height="281"></canvas>
      </div></div>`;
      this.$ = (selector) => root.querySelector(selector);
      this.layers = ['near', 'full'].map((kind) => {
        const canvas = this.$(`.fx.${kind}`);
        return { canvas, draw: canvas.getContext('2d'), px: new Pixels(canvas.width, canvas.height), effect: null };
      });
      root.querySelectorAll('.tile').forEach((tile) => {
        const image = new ImageData(16, 16);
        new Uint32Array(image.data.buffer).set(SPRITES[tile.dataset.line]);
        tile.firstChild.getContext('2d').putImageData(image, 0, 0);
        tile.onclick = () => this.send(tile.dataset.line, tile);
      });
      root.querySelectorAll('.words').forEach((button) => { button.onclick = () => this.speak(button.textContent); });
      this.$('.talk').onclick = () => this.open(this.$('.tray').hidden);
      this.$('.more').onclick = () => { this.$('.menu').hidden = !this.$('.menu').hidden; };
      this.$('.menu input').onchange = (event) => { this.big = event.target.checked; };
      this.$('.confirm').onclick = play;
      this.$('.board').onclick = (event) => this.tap(event);
      // A tap wipes the glass; it never reaches the board hidden underneath.
      this.layers[1].canvas.onpointerdown = () => { this.layers[1].wiped ??= performance.now(); };
    }

    get peer() { return phones.find((phone) => phone !== this); }

    open(show) {
      this.$('.tray').hidden = !show;
      this.$('.talk').setAttribute('aria-expanded', String(show));
    }
    tap(event) {
      if (game.turn !== this.me || game.won) return;
      const box = this.$('.board').getBoundingClientRect();
      const cell = (value, size) => Math.round((value / size - X0) / STEP);
      const x = cell(event.clientX - box.left, box.width), y = cell(event.clientY - box.top, box.height);
      if (x < 0 || y < 0 || x >= N || y >= N || game.stones.has(y * N + x)) return;
      if (game.pick === y * N + x) return play();
      game.pick = y * N + x;
      this.paint();
    }
    paint() {
      const mine = game.turn === this.me && !game.won;
      const pick = mine ? game.pick : null;
      this.$('.turn b').textContent = game.won ? (game.won === this.me ? '你赢了' : '对手赢了') : mine ? '轮到你落子' : '轮到对手落子';
      this.root.querySelectorAll('.seat').forEach((seat) => {
        const active = !game.won && Number(seat.dataset.side) === game.turn;
        seat.classList.toggle('active', active);
        seat.querySelector('small').textContent = game.won ? '' : active ? '当前回合' : '等待中';
      });
      const place = (i) => `left:${(X0 + STEP * (i % N)) * 100}%;top:${(X0 + STEP * Math.floor(i / N)) * 100}%`;
      this.$('.stones').innerHTML = [...game.stones].map(([i, side]) =>
        `<span class="stone s${side}${i === game.last ? ' last' : ''}" style="${place(i)}"></span>`).join('')
        + (pick === null ? '' : `<span class="ghost" style="${place(pick)}"></span>`);
      this.$('.hint').textContent = game.won ? '' : pick !== null ? `已选 ${name(pick)}。再点同一处或按下方按钮确认。`
        : mine ? '单击交叉点预选，再点同一处确认落子。' : '等待对手落子。';
      this.$('.confirm').textContent = pick === null ? '确认落子' : `确认 ${name(pick)}`;
      this.$('.confirm').disabled = pick === null;
    }

    /** Centre of an element, in effect cells. */
    spot(node) {
      const a = node.getBoundingClientRect(), b = this.$('.screen').getBoundingClientRect(), k = 390 / b.width / CELL;
      return { x: (a.left + a.width / 2 - b.left) * k, y: (a.top + a.height / 2 - b.top) * k };
    }
    seat(side) { return this.spot(this.$(`.seat[data-side="${side}"]`)); }

    send(id, tile) {
      const now = performance.now();
      if (now < this.readyAt) return;
      this.readyAt = now + COOLDOWN;
      const { thrown } = LINES[id], from = this.spot(tile);
      this.open(false);
      this.start(0, id, { from, to: this.seat(thrown ? 3 - this.me : this.me), large: false });
      wake();
      setTimeout(() => this.peer.receive(id), 260);
      follow(this.peer);
    }
    receive(id) {
      const from = this.seat(3 - this.me);
      if (this.big) this.start(1, id, { from, large: true });
      else this.start(0, id, { from, to: this.seat(LINES[id].thrown ? this.me : 3 - this.me), large: false });
      wake();
    }
    speak(text) {
      this.open(false);
      this.bubble(this.me, text);
      setTimeout(() => this.peer.bubble(this.me, text), 160);
      follow(this.peer);
    }
    bubble(side, text) {
      const seat = this.$(`.seat[data-side="${side}"]`);
      seat.querySelector('.say')?.remove();
      const node = document.createElement('div');
      node.className = `say ${side === this.me ? 'mine' : 'theirs'}`;
      node.setAttribute('role', 'status');
      node.textContent = text;
      seat.append(node);
      setTimeout(() => node.remove(), WORDS_SHOWN);
    }

    start(index, id, options) {
      const layer = this.layers[index];
      layer.effect = create(id, layer.px, options);
      layer.began = performance.now();
      layer.wiped = null;
      layer.felt = false;
      layer.canvas.classList.add('on');
    }
    frame(now) {
      let live = false, shake = [0, 0];
      for (const layer of this.layers) {
        const { effect, px } = layer;
        if (!effect) continue;
        const wipe = layer.wiped ? (now - layer.wiped) / 160 : 0;
        // Without motion the landed picture simply appears and leaves.
        const t = still.matches ? effect.still ?? effect.hit + 0.7 : (now - layer.began) / 1000;
        px.clear();
        if (wipe >= 1 || (still.matches ? now - layer.began > 1600 : t >= effect.length)) {
          layer.effect = null;
          layer.canvas.classList.remove('on');
        } else {
          live = true;
          effect.draw(px, t);
          px.dissolve(wipe);
          if (!still.matches && !wipe && effect.shake) shake = effect.shake(t);
          if (!layer.felt && t >= effect.hit) {
            layer.felt = true;
            if (layer === this.layers[1]) navigator.vibrate?.(30);
          }
        }
        layer.draw.putImageData(px.image, 0, 0);
      }
      this.$('.app').style.transform = shake[0] || shake[1] ? `translate(${shake[0].toFixed(1)}px, ${shake[1].toFixed(1)}px)` : '';
      const wait = Math.max(0, (this.readyAt - now) / COOLDOWN);
      this.$('.tray').style.setProperty('--wait', wait);
      this.root.querySelectorAll('.tile').forEach((tile) => { tile.disabled = wait > 0; });
      return live || wait > 0;
    }
  }

  let looping = false;
  function loop(now) {
    looping = phones.map((phone) => phone.frame(now)).some(Boolean);
    if (looping) requestAnimationFrame(loop);
  }
  function wake() { if (!looping) { looping = true; requestAnimationFrame(loop); } }
  /** On a narrow window only one phone fits, so move to whoever is on the receiving end. */
  function follow(phone) {
    if (innerWidth <= 760) setTimeout(() => phone.root.scrollIntoView({ behavior: 'smooth', inline: 'center' }), 120);
  }
  function fit() {
    const narrow = innerWidth <= 760;
    const scale = Math.min(1.1, (innerHeight - 66) / 844, (narrow ? innerWidth - 24 : (innerWidth - 150) / 2) / 390);
    document.documentElement.style.setProperty('--s', scale.toFixed(4));
  }

  const phones = [new Phone(1, '你'), new Phone(2, '好友')];
  document.getElementById('stage').append(...phones.map((phone) => phone.root));
  addEventListener('resize', fit);
  fit();
  phones.forEach((phone) => phone.paint());
  phones[0].open(true);
  window.phones = phones;
})();
