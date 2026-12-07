(() => {
  'use strict';
  const games = [
    { id: 'gomoku', title: '五子棋', en: 'GOMOKU', size: '15 × 15', rule: '黑先白后，无禁手。横、竖或斜向率先连成五颗或更多同色棋子即胜。满盘无人连五则和棋。' },
    { id: 'reversi', title: '黑白棋', en: 'REVERSI', size: '8 × 8', rule: '落子夹住对方棋子并翻面。双方都无子可下时，棋子多的一方获胜。' },
    { id: 'tic', title: '井字棋', en: 'TIC-TAC-TOE', size: '3 × 3', rule: '叉先圈后，横、竖或斜向先连成三个相同符号的一方获胜。' },
    { id: 'four', title: '四子棋', en: 'CONNECT FOUR', size: '7 × 6', rule: '选择一列投子，棋子落到最底部的空格。率先横、竖或斜向连成四子的获胜。' },
    { id: 'xiangqi', title: '中国象棋', en: 'XIANGQI', size: '9 × 10', rule: '红方先行。被将军时必须应将，不能让将帅无子相隔地对脸。将死或困毙的一方判负。' },
    { id: 'football', title: '指令足球', en: 'TACTICAL FOOTBALL', size: '7 × 5', rule: '双方同时选择指令，依次结算移动、抢断与射门。先得三球，或第 24 回合结束时比分领先的一方获胜。' },
    { id: 'quoridor', title: '步步为营', en: 'QUORIDOR', size: '9 × 9', rule: '每回合走棋或放墙，二选一。墙不可封死任何一方的路线。先到对面底线即胜。' },
  ];
  const gameIndex = Object.fromEntries(games.map((game, i) => [game.id, { ...game, number: `0${i + 1}` }]));
  const modes = { easy: '简单', normal: '普通', hard: '困难' };
  const roomCode = 'QJ-5319';
  const get = (id) => document.getElementById(id);
  const top = get('top-bar');
  const main = get('main');
  const tabs = get('tabs');
  const icon = (id, cls = '') => `<svg class="icon ${cls}" aria-hidden="true"><use href="#i-${id}"/></svg>`;
  const nav = (page) => `#${page}`;
  const number = (i) => String(i).padStart(2, '0');
  const route = () => (location.hash.slice(1) || 'games').split('/');
  const onMatch = () => route()[0] === 'match';
  let match = null;
  let difficulty = 'normal';
  let invite = 'none';

  function go(path) {
    if (location.hash === nav(path)) render();
    else location.hash = nav(path);
  }
  function intro(kicker, title, caption, cls = '') {
    return `<div class="intro ${cls}"><div class="mono kicker">${kicker}</div><h1>${title}</h1><p>${caption}</p></div>`;
  }
  function link(path, title, glyph, caption = '', cls = '') {
    return `<a class="row-link ${cls}" href="${nav(path)}">${icon(glyph)}<span>${title}${caption ? `<small>${caption}</small>` : ''}</span>${icon('arrow')}</a>`;
  }
  function key(path, label, glyph, first = false) {
    return `<a class="key${first ? ' primary' : ''}" href="${nav(path)}">${glyph ? icon(glyph) : ''}${label}</a>`;
  }
  function action(id, label, first = false, type = 'button') {
    return `<button type="${type}" id="${id}" class="key${first ? ' primary' : ''}">${label}</button>`;
  }
  function header(page, label, back, slot = '') {
    top.innerHTML = back
      ? `<a href="${nav(back)}" class="back" aria-label="返回">${icon('arrow')}</a><span class="top-title">${label}</span>${slot}`
      : `<a href="#games" class="brand" aria-label="棋间游戏首页">${icon('logo')}棋间</a><span class="prototype-mark">网页原型</span>`;
    tabs.hidden = Boolean(back);
    if (!back) tabs.innerHTML = [
      ['games', '游戏', 'grid'], ['friends', '好友', 'person'], ['invites', '邀请', 'mail'],
    ].map(([id, text, glyph]) => `<a href="${nav(id)}"${id === page ? ' aria-current="page"' : ''}>${icon(glyph)}${text}</a>`).join('');
  }

  function heroArt() {
    // A cutaway of the featured game's board, used as the cartridge's icon.
    const chip = (x, y, light) => `<g transform="translate(${x} ${y})"><path fill="#5e423e" d="M3 1h10v2h3v6h-3v2H3V9H0V3h3z"/><path fill="${light ? '#fff0c8' : '#25273f'}" d="M3 0h10v2h3v5h-3v2H3V7H0V2h3z"/><path fill="${light ? '#fffdf0' : '#626b8d'}" d="M4 1h8v1H4zM2 3h2v2H2z"/></g>`;
    return `<svg viewBox="0 0 142 108" class="hero-art" aria-hidden="true">
      <path fill="#262f53" d="M30 32h92v6h8v44h-4v7h-6v6H29v-5h-8V48h5V36h4z"/>
      <path fill="#181d34" d="M26 23h90v4h7v6h3v51h-5v6h-5v4H26v-4h-8v-6h-3V37h4v-8h7z"/>
      <path fill="#a16b58" d="M24 20h90v4h8v5h4v48h-4v7h-8v5H24v-5h-7v-5h-4V33h4v-8h7z"/>
      <path fill="#f0cf98" d="M24 20h90v4h8v5h4v41h-4v7h-8v5H24v-5h-7v-5h-4V33h4v-8h7z"/>
      <path fill="#ba845d" d="M24 26h90v1H24zm-6 44h101v1H18z"/><path fill="#fbe8b9" d="M24 23h89v2H24zm-8 11h2v34h-2z"/>
      <path fill="none" stroke="#946341" d="M27 31h86m-86 8h86m-86 8h86m-86 8h86m-86 8h86m-86 8h86M30 31v40m13-40v40m13-40v40m13-40v40m13-40v40m13-40v40m13-40v40"/>
      ${chip(35, 44, false)}${chip(48, 36, true)}${chip(61, 44, false)}${chip(74, 52, true)}${chip(87, 60, false)}
      <path fill="#ffd25d" d="M117 9h2v4h4v2h-4v4h-2v-4h-4v-2h4zM7 76h2v3h3v2H9v3H7v-3H4v-2h3zM129 58h3v3h-3z"/>
      <path fill="#9baaf0" d="M29 13h3v2h-3zM36 13h7v2h-7zM102 98h14v2h-14zM119 98h4v2h-4z"/>
    </svg>`;
  }

  function lobby() {
    return `${intro('GAME SELECT', '游戏大厅', '选一款棋，和好友或电脑来一局。', 'lobby-intro')}
      ${match && !match.result ? link('match', '返回当前对局', 'gomoku', match.mode === 'friend' ? '五子棋 · 好友演示' : `五子棋 · ${modes[match.difficulty]} AI`, 'resume') : ''}
      <a class="hero" href="#game/gomoku"><div class="hero-copy"><span class="mono">01 / GOMOKU</span><h2>五子棋</h2><p>15 路 · 率先连五</p><span class="hero-cta">选这桌${icon('caret')}</span></div>${heroArt()}<span class="hero-flute" aria-hidden="true"></span></a>
      <div class="section"><h2>更多游戏</h2><span class="mono">02 — 07</span></div>
      <div class="library">${games.slice(1).map((game) => `<a href="${nav(`game/${game.id}`)}" class="game-card">${icon(game.id)}<span class="card-copy"><span class="mono">${gameIndex[game.id].number}</span><strong>${game.title}</strong></span><i class="card-end" aria-hidden="true"></i></a>`).join('')}</div>
      ${link('join', '加入好友房间', 'door', '', 'quick-row')}`;
  }
  function detail(game) {
    return `${intro(`CARTRIDGE ${game.number}`, game.title, `${game.en} · ${game.size}`)}
      <div class="block game-stamp">${icon(game.id)}<div><h2>怎么玩</h2><p class="note">${game.rule}</p></div></div>
      <div class="section"><h2>选择开局方式</h2><span class="mono">PLAY MODE</span></div>
      <div class="stack">${key(`ai/${game.id}`, '离线人机', 'cpu', true)}${key(`online/${game.id}`, '好友开局', 'person')}</div>
      ${game.id === 'gomoku' ? '' : '<p class="note note-box">这款游戏已展示详情和开局入口；可下棋的原型只演示五子棋。</p>'}`;
  }
  function aiSetup(game) {
    const playable = game.id === 'gomoku';
    const options = [['easy', '适合刚开始玩'], ['normal', '会主动拦截连五'], ['hard', '会提前争夺活路']];
    return `${intro('GAME CPU', '选择难度', playable ? '离线五子棋 · 你执黑先行。' : `${game.title} · 开局页设计预览。`)}
      <form id="ai-form"><fieldset class="mode-list"><legend>人机难度</legend>${options.map(([id, text]) => `<label class="mode"><input type="radio" name="difficulty" value="${id}"${difficulty === id ? ' checked' : ''}><strong>${modes[id]}</strong>${playable ? `<small>${text}</small>` : ''}</label>`).join('')}</fieldset>
      ${action('ai-start', playable ? '开始对局' : '改试玩五子棋', true, 'submit')}
      ${playable ? '<button type="button" class="text-link" id="endgame">试个残局（一步连五）</button>' : ''}</form>`;
  }
  function friends() {
    return `${intro('FRIENDS', '好友', '网页原型中的好友是模拟数据。')}
      <div class="block friend">${icon('person')}<h2>小方</h2><span>演示好友</span></div>
      <div class="quick-row">${key('online/gomoku', '邀请下五子棋', 'mail', true)}</div>`;
  }
  function online(game) {
    return `${intro('GAME LINK', '好友开局', `${game.title} · 好友和房间均为网页演示。`)}
      ${game.id !== 'gomoku' ? '<p class="note note-box">以下流程以五子棋演示，不会开始其他棋种的实战。</p>' : ''}
      <div class="stack">${action('send-invite', `${icon('mail')} 邀请小方`, true)}${key('room', '创建演示房间', 'door')}${key('join', '输入游戏邀请码', 'arrow')}</div>`;
  }
  function invites() {
    const status = { none: '还没有邀请', pending: '已发出 · 等待小方接受', accepted: '小方已接受邀请', canceled: '邀请已取消' }[invite];
    return `${intro('INBOX', '邀请', '体验发出邀请和好友接受；不会联系真实好友。')}
      <div class="stack"><div class="block friend">${icon('mail')}<h2>${status}</h2></div>
      ${invite === 'pending' ? `${action('accept-invite', '模拟好友接受并开局', true)}${action('cancel-invite', '取消邀请')}` : key('online/gomoku', '发一条演示邀请', 'person', true)}</div>`;
  }
  function room() {
    return `${intro('GAME LINK / HOST', '好友房间', '这是五子棋演示房间，不会连接中继。')}
      <div class="stack"><div class="block stack"><label for="room-code">演示邀请码</label><input type="text" id="room-code" class="copy-code" value="${roomCode}" readonly><p class="note" id="copy-note" role="status">可用于体验「加入好友房间」。</p></div>
      ${action('fake-join', '模拟好友加入并开局', true)}${action('copy-code', '复制演示码')}</div>`;
  }
  function join() {
    return `${intro('GAME LINK / JOIN', '加入好友房间', '使用演示邀请码进入五子棋，不需要配对或联网。')}
      <form class="stack" id="join-form"><label for="join-code">游戏邀请码</label><input class="field" id="join-code" required maxlength="12" autocomplete="off" autocapitalize="characters" spellcheck="false" placeholder="例如 ${roomCode}">
      <p class="warning" id="join-error" role="alert" hidden></p>${action('join-start', '加入并开局', true, 'submit')}<button type="button" id="sample-code" class="text-link">填入演示码</button></form>`;
  }

  const width = 15;
  const count = width * width;
  const middle = (count - 1) / 2;
  const directions = [[1, 0], [0, 1], [1, 1], [1, -1]];
  const inBounds = (x, y) => x >= 0 && y >= 0 && x < width && y < width;
  const xy = (i) => [i % width, Math.floor(i / width)];
  const coordinate = (i) => { const [x, y] = xy(i); return `${String.fromCharCode(65 + x)}${y + 1}`; };
  function at(x, y) { return y * width + x; }
  function ends(board, i, player, dx, dy) {
    const [x, y] = xy(i);
    const line = [i];
    let open = 0;
    for (const sign of [-1, 1]) {
      let cx = x + sign * dx, cy = y + sign * dy;
      while (inBounds(cx, cy) && board[at(cx, cy)] === player) {
        if (sign === -1) line.unshift(at(cx, cy)); else line.push(at(cx, cy));
        cx += sign * dx;
        cy += sign * dy;
      }
      if (inBounds(cx, cy) && board[at(cx, cy)] === 0) open++;
    }
    return { line, open };
  }
  function win(board, i, player) {
    return directions.map(([dx, dy]) => ends(board, i, player, dx, dy).line).find((line) => line.length >= 5) || null;
  }
  function quickAi(board, level) {
    const empty = board.flatMap((piece, index) => piece ? [] : [index]);
    const immediate = empty.find((i) => win(board, i, 2));
    if (immediate !== undefined) return immediate;
    if (level !== 'easy') {
      const block = empty.find((i) => win(board, i, 1));
      if (block !== undefined) return block;
    }
    const weight = [0, 1, 6, 38, 220, 1200];
    function potential(i, player) {
      return directions.reduce((score, [dx, dy]) => {
        const { line, open } = ends(board, i, player, dx, dy);
        return score + weight[line.length] * (open === 2 ? 1 : open === 1 ? 0.4 : 0);
      }, 0);
    }
    function score(i) {
      const [x, y] = xy(i);
      const proximity = (14 - Math.abs(x - 7) - Math.abs(y - 7)) / 100;
      if (level === 'hard') return potential(i, 2) + 0.92 * potential(i, 1) + proximity;
      if (level === 'normal') return potential(i, 2) + proximity;
      return proximity;
    }
    let best = empty[0], high = -Infinity;
    empty.forEach((i) => { const value = score(i); if (value > high) { best = i; high = value; } });
    return best;
  }
  function start(mode, endgame = false) {
    const board = Array(count).fill(0);
    let last = -1;
    if (endgame) {
      [[5,7], [6,7], [7,7], [8,7]].forEach(([x, y]) => { board[at(x, y)] = 1; });
      [[5,6], [6,6], [8,6], [4,7]].forEach(([x, y]) => { board[at(x, y)] = 2; });
      last = at(4, 7);
    }
    match = { mode, difficulty, board, selected: -1, cursor: endgame ? at(9, 7) : middle, last, turn: 1, result: null, line: null, endgame };
    go('match');
  }
  function play(i, player) {
    const game = match;
    game.board[i] = player;
    game.last = i;
    game.selected = -1;
    game.endgame = false;
    game.line = win(game.board, i, player);
    if (game.line) game.result = player === 1 ? 'win' : 'loss';
    else if (game.board.every(Boolean)) game.result = 'draw';
    else game.turn = 3 - player;
    if (onMatch()) {
      paintMatch();
      if (game.result) get('result-heading').focus();
    }
    if (game.result || player !== 1) return;
    setTimeout(() => {
      if (match !== game || game.turn !== 2 || game.result) return;
      play(quickAi(game.board, game.mode === 'friend' ? 'normal' : game.difficulty), 2);
    }, 420);
  }
  function choose(i) {
    if (match.turn !== 1 || match.result || match.board[i]) return;
    match.cursor = i;
    if (match.selected === i) play(i, 1);
    else { match.selected = i; paintMatch(); }
  }
  function moveCursor(dx, dy, keyboard) {
    let [x, y] = xy(match.cursor);
    do { x += dx; y += dy; }
    while (!keyboard && inBounds(x, y) && match.board[at(x, y)]);
    if (!inBounds(x, y)) return;
    match.cursor = at(x, y);
    if (match.turn === 1 && !match.result && !match.board[match.cursor]) match.selected = match.cursor;
    else if (keyboard) match.selected = -1;
    paintMatch();
    if (keyboard) get('points').children[match.cursor].focus({ preventScroll: true });
  }
  function boardSvg() {
    const axes = Array.from({ length: width }, (_, i) => `M${i + .5},.5v14M.5,${i + .5}h14`).join('');
    return `<svg class="board-lines" viewBox="0 0 15 15" aria-hidden="true"><path d="${axes}" fill="none" stroke="#8a6748" stroke-width=".037"/>${[[3,3],[11,3],[7,7],[3,11],[11,11]].map(([x, y]) => `<rect x="${x+.43}" y="${y+.43}" width=".14" height=".14" fill="#6e4b33"/>`).join('')}</svg>`;
  }
  function matchView() {
    return `<div class="versus">
        <div class="side" id="side-black"><span class="stone black" aria-hidden="true"></span><div><strong>你</strong><small>黑棋 / 先行</small></div></div>
        <span class="mono" aria-hidden="true">VS</span>
        <div class="side" id="side-white"><span class="stone white" aria-hidden="true"></span><div><strong>${match.mode === 'friend' ? '小方（演示）' : '电脑'}</strong><small>白棋</small></div></div></div>
      <div class="turn"><strong id="turn-text" role="status"></strong><span class="mono" id="move-count" aria-hidden="true"></span></div>
      <div class="board-paper"><div class="board-frame">
        <div class="axis-x" aria-hidden="true">${Array.from({ length: width }, (_, i) => `<span>${String.fromCharCode(65 + i)}</span>`).join('')}</div>
        <div class="axis-y" aria-hidden="true">${Array.from({ length: width }, (_, i) => `<span>${i + 1}</span>`).join('')}</div>
        <div class="board-face">${boardSvg()}<div class="points" id="points" role="group" aria-label="五子棋棋盘；方向键选点，按回车键选择或确认" aria-describedby="match-hint">${Array.from({ length: count }, (_, i) => `<button type="button" data-index="${i}" class="point" tabindex="-1"></button>`).join('')}</div><svg class="win-line" id="win-line" viewBox="0 0 15 15" aria-hidden="true"></svg></div>
      </div></div>
      <p class="match-hint" id="match-hint"></p>
      <div class="match-actions" id="match-actions"><div class="dpad" role="group" aria-label="移动所选落点">${[
        ['左移', -1, 0, 'west'], ['上移', 0, -1, 'north'], ['下移', 0, 1, 'south'], ['右移', 1, 0, ''],
      ].map(([label, dx, dy, cls]) => `<button class="key" type="button" aria-label="${label}" data-step="${dx} ${dy}">${icon('arrow', cls)}</button>`).join('')}</div>
      <button type="button" class="key primary confirm" id="confirm-move">确认落子</button></div>
      <div id="outcome-slot"></div>`;
  }
  function setText(id, text) { const node = get(id); if (node.textContent !== text) node.textContent = text; }
  function paintMatch() {
    const { board, selected, cursor, last, turn, result, line, endgame } = match;
    const canPlay = !result && turn === 1;
    const foe = match.mode === 'friend' ? '演示好友' : '电脑';
    setText('turn-text', result ? '对局结束' : canPlay ? '轮到你' : `${foe}落子中`);
    setText('move-count', `${number(board.filter(Boolean).length)} / MOVES`);
    get('side-black').classList.toggle('active', canPlay);
    get('side-white').classList.toggle('active', !result && !canPlay);
    setText('match-hint', result ? '棋盘保留最后一手。' : selected >= 0 ? `已选 ${coordinate(selected)}，再点一次或按确认落子。` : endgame ? '残局提示：试试 J8，一步连成五子。' : canPlay ? '点交叉点选中，再点一次确认；也可用方向键。' : `等待${foe}走完这一手。`);
    const points = get('points').children;
    board.forEach((piece, i) => {
      const point = points[i];
      const isSelected = i === selected;
      point.className = `point${isSelected ? ' selected' : ''}${i === last ? ' last' : ''}${line?.includes(i) ? ' winner' : ''}`;
      point.setAttribute('aria-label', `${coordinate(i)}，${piece ? piece === 1 ? '黑棋' : '白棋' : '空位'}${i === last ? '，最近一手' : ''}${isSelected ? '，已选' : ''}`);
      point.setAttribute('aria-disabled', String(!canPlay || Boolean(piece)));
      point.tabIndex = i === cursor ? 0 : -1;
      if (point.dataset.piece !== String(piece)) {
        point.innerHTML = piece ? `<span class="stone ${piece === 1 ? 'black' : 'white'}" aria-hidden="true"></span>` : '';
        point.dataset.piece = piece;
      }
    });
    get('confirm-move').disabled = !canPlay || selected < 0;
    setText('confirm-move', selected < 0 ? '确认落子' : `确认 ${coordinate(selected)}`);
    const arrows = get('match-actions').querySelectorAll('[data-step]');
    arrows.forEach((button) => { button.disabled = !canPlay; });
    if (!result) return;
    get('match-actions').hidden = true;
    if (line) {
      const [x1, y1] = xy(line[0]), [x2, y2] = xy(line.at(-1));
      get('win-line').innerHTML = `<path d="M${x1+.5} ${y1+.5}L${x2+.5} ${y2+.5}" stroke="#c46b37" stroke-width=".12" fill="none"/>`;
    }
    const title = { win: '你赢了', loss: '你输了', draw: '和棋' }[result];
    const explanation = { win: '黑棋率先连五', loss: '白棋率先连五', draw: '满盘无人连五' }[result];
    get('outcome-slot').innerHTML = `<section class="outcome"><span class="mono">GAME OVER / ${result.toUpperCase()}</span><h2 id="result-heading" tabindex="-1">${icon('spark')}${title}</h2><p class="note">${explanation}</p><div class="outcome-actions">${action('rematch', match.mode === 'friend' ? '再演示一局' : '再来一局', true)}${key(match.mode === 'friend' ? 'online/gomoku' : 'ai/gomoku', match.mode === 'friend' ? '返回好友开局' : '更换难度')}</div></section>`;
    get('rematch').onclick = () => start(match.mode);
  }
  function bindMatch() {
    const points = get('points');
    points.addEventListener('click', (e) => {
      const point = e.target.closest('[data-index]');
      if (point) choose(Number(point.dataset.index));
    });
    points.addEventListener('keydown', (e) => {
      const steps = { ArrowLeft: [-1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowRight: [1, 0] };
      const step = steps[e.key];
      if (step) { e.preventDefault(); moveCursor(...step, true); }
    });
    get('match-actions').querySelectorAll('[data-step]').forEach((button) => {
      const [dx, dy] = button.dataset.step.split(' ').map(Number);
      button.onclick = () => moveCursor(dx, dy, false);
    });
    get('confirm-move').onclick = () => { if (match.selected >= 0) play(match.selected, 1); };
    paintMatch();
  }

  function on(id, handler) { get(id).onclick = handler; }
  function bind(page, game) {
    if (page === 'match') bindMatch();
    if (page === 'ai') {
      const form = get('ai-form');
      function pick() { difficulty = new FormData(form).get('difficulty'); }
      form.onchange = pick;
      form.onsubmit = (event) => { event.preventDefault(); pick(); if (game.id === 'gomoku') start('ai'); else go('ai/gomoku'); };
      if (game.id === 'gomoku') on('endgame', () => { pick(); start('ai', true); });
    }
    if (page === 'online') on('send-invite', () => { invite = 'pending'; go('invites'); });
    if (page === 'invites' && invite === 'pending') {
      on('accept-invite', () => { invite = 'accepted'; start('friend'); });
      on('cancel-invite', () => { invite = 'canceled'; render(); });
    }
    if (page === 'room') {
      on('fake-join', () => start('friend'));
      on('copy-code', async () => {
        const note = get('copy-note');
        const code = get('room-code');
        try { await navigator.clipboard.writeText(roomCode); note.textContent = '已复制演示码。'; }
        catch { if (code.isConnected) { code.select(); note.textContent = '已选中演示码，可以手动复制。'; } }
      });
    }
    if (page === 'join') {
      const field = get('join-code');
      const error = get('join-error');
      function clearError() { error.hidden = true; field.removeAttribute('aria-invalid'); }
      field.oninput = clearError;
      on('sample-code', () => { field.value = roomCode; clearError(); field.focus(); });
      get('join-form').onsubmit = (e) => {
        e.preventDefault();
        if (field.value.trim().toUpperCase() === roomCode) { start('friend'); return; }
        error.textContent = '邀请码不匹配。可点下方「填入演示码」再试。';
        error.hidden = false;
        field.setAttribute('aria-invalid', 'true');
        field.focus();
      };
    }
  }
  function render() {
    let [page, gameId] = route();
    const game = Object.hasOwn(gameIndex, gameId) ? gameIndex[gameId] : gameIndex.gomoku;
    let content, title, back, slot;
    if (page === 'game') { content = detail(game); title = '游戏详情'; back = 'games'; }
    else if (page === 'ai') { content = aiSetup(game); title = game.title; back = `game/${game.id}`; }
    else if (page === 'online') { content = online(game); title = game.title; back = `game/${game.id}`; }
    else if (page === 'room') { content = room(); title = '创建房间'; back = 'online/gomoku'; }
    else if (page === 'join') { content = join(); title = '游戏邀请码'; back = 'games'; }
    else if (page === 'friends') content = friends();
    else if (page === 'invites') content = invites();
    else if (page === 'match' && match) {
      content = matchView(); title = '五子棋'; back = 'games';
      slot = `<span class="tag top-slot">${match.mode === 'friend' ? '好友演示' : `${modes[match.difficulty]} AI`}</span>`;
    } else { page = 'games'; content = lobby(); }
    header(page, title, back, slot);
    main.classList.toggle('match-screen', page === 'match');
    main.innerHTML = content;
    bind(page, game);
    window.scrollTo(0, 0);
    main.focus({ preventScroll: true });
  }
  window.addEventListener('hashchange', render);
  render();
})();
