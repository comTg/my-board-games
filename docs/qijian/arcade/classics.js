// 仅供网页同屏试打。每一步返回一个新局面，方便回看和悔棋。
const classics = (() => {
  const start = (scene, data) => ({ scene, turn: 1, step: 0, result: '', ...data });
  const name = side => side === 1 ? '红方' : '蓝方';
  const win = (s, why) => `${name(s.turn)}胜 · ${why}`;
  const tally = (a, b) => `${a === b ? '和棋' : name(a > b ? 1 : -1) + '胜'} · ${a} : ${b}`;
  const coord = i => 'ABCDEFG'[i % 7] + (Math.floor(i / 7) + 1);
  const animal = p => ' 鼠猫狗狼豹虎狮象'[Math.abs(p)];
  const water = i => i >= 21 && i < 42 && [1, 2, 4, 5].includes(i % 7);
  const den = i => i === 3 ? -1 : i === 59 ? 1 : 0;
  const trap = i => [2, 4, 10].includes(i) ? -1 : [52, 58, 60].includes(i) ? 1 : 0;

  function createJungle(scene = 0) {
    const board = Array(63).fill(0);
    if (!scene) {
      [-7,0,0,0,0,0,-6, 0,-3,0,0,0,-2,0, -1,0,-5,0,-4,0,-8].forEach((p, i) => {
        if (p) { board[i] = p; board[62-i] = -p; }
      });
    } else if (scene === 1) {
      Object.assign(board, { 14: -8, 21: 1, 20: -3, 47: 2 });
    } else if (scene === 2) {
      Object.assign(board, { 28: 6, 34: 7, 32: -1, 9: -5 });
    } else {
      Object.assign(board, { 10: 2, 20: -6, 44: 8 });
    }
    const s = start(scene, { board, last: [] });
    s.seen = [key(s)];
    return s;
  }
  const key = s => `${s.turn}:${s.board.join(',')}`;
  function moves(s, from) {
    const p = s.board[from], rank = Math.abs(p);
    if (s.result || Math.sign(p) !== s.turn) return [];
    const targets = [];
    for (const delta of [-7, 7, -1, 1]) {
      if ((delta === 1 && from % 7 === 6) || (delta === -1 && from % 7 === 0)) continue;
      let to = from + delta;
      if (rank === 6 || rank === 7) {
        while (water(to) && !s.board[to]) to += delta;
      }
      if (to < 0 || to >= 63 || den(to) === s.turn || (water(to) && rank !== 1)) continue;
      const other = s.board[to];
      if (other) {
        if (Math.sign(other) === s.turn || water(to) !== water(from) || trap(from) === -s.turn) continue;
        const enemy = Math.abs(other);
        if (trap(to) !== s.turn && !(rank === 1 && enemy === 8)) {
          if (rank < enemy || (rank === 8 && enemy === 1)) continue;
        }
      }
      targets.push(to);
    }
    return targets;
  }
  function move(s, from, to) {
    if (!moves(s, from).includes(to)) return s;
    const board = s.board.slice();
    board[to] = board[from];
    board[from] = 0;
    const next = { ...s, board, last: [from, to], turn: -s.turn, step: s.step + 1 };
    const id = key(next);
    next.seen = [...s.seen, id];
    if (den(to)) next.result = win(s, '占领兽穴');
    else if (!board.some(p => Math.sign(p) === next.turn)) next.result = win(s, '吃光敌子');
    else if (!board.some((_, i) => moves(next, i).length)) next.result = win(s, '对方无路可走');
    else if (next.seen.filter(k => k === id).length >= 3) next.result = '和棋 · 三次重复';
    else if (next.step === 256) next.result = '和棋 · 256 手';
    return next;
  }

  // 前 20 条边为横边，后 20 条为竖边，各自从左上逐行编号。
  function boxEdges(i) {
    const left = 20 + i + Math.floor(i / 4);
    return [i, i + 4, left, left + 1];
  }
  function createBoxes(scene = 0) {
    const edges = Array(40).fill(0);
    if (scene) [1, 5, 21, 2, 6, 23].forEach((e, i) => edges[e] = i % 2 ? -1 : 1);
    return start(scene, { edges, cells: Array(16).fill(0), step: scene ? 6 : 0 });
  }
  function line(s, edge) {
    if (s.result || s.edges[edge] !== 0) return s;
    const edges = s.edges.slice();
    edges[edge] = s.turn;
    let gain = 0;
    const cells = s.cells.map((owner, i) => {
      if (owner || !boxEdges(i).every(e => edges[e])) return owner;
      gain++;
      return s.turn;
    });
    const next = { ...s, cells, edges, gain, last: edge, step: s.step + 1, turn: gain ? s.turn : -s.turn };
    if (cells.every(Boolean)) {
      const red = cells.filter(p => p === 1).length;
      next.result = tally(red, 16 - red);
    }
    return next;
  }

  // 0..5 下排从左到右，6 红仓；7..12 上排从右到左，13 蓝仓。
  const own = (i, turn) => turn === 1 ? i >= 0 && i < 6 : i >= 7 && i < 13;
  function createKalah(scene = 0) {
    return start(scene, { pits: scene ? [2,0,3,3,1,1,14, 4,1,0,2,3,2,12] :
      Array.from({ length: 14 }, (_, i) => i % 7 === 6 ? 0 : 4) });
  }
  const sum = a => a.reduce((x, y) => x + y, 0);
  function sow(s, pit) {
    if (s.result || !own(pit, s.turn) || !s.pits[pit]) return s;
    const pits = s.pits.slice(), home = s.turn === 1 ? 6 : 13;
    let count = pits[pit], end = pit, captured = 0;
    pits[pit] = 0;
    while (count > 0) {
      end = (end + 1) % 14;
      if (end === 19 - home) continue;
      pits[end]++;
      count--;
    }
    if (own(end, s.turn) && pits[end] === 1 && pits[12-end]) {
      captured = pits[12-end] + 1;
      pits[home] += captured;
      pits[12-end] = pits[end] = 0;
    }
    const next = { ...s, pits, end, captured, last: pit, step: s.step + 1, turn: end === home ? s.turn : -s.turn };
    const red = sum(pits.slice(0, 6)), blue = sum(pits.slice(7, 13));
    if (!red || !blue) {
      pits[6] += red;
      pits[13] += blue;
      pits.fill(0, 0, 6).fill(0, 7, 13);
      next.result = tally(pits[6], pits[13]);
    }
    return next;
  }
  return {
    name, coord, animal, den, water, trap, moves, own,
    jungle: { create: createJungle, play: move },
    boxes: { create: createBoxes, play: line },
    kalah: { create: createKalah, play: sow }
  };
})();
