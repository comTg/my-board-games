// 后两批只演示一次选择与反馈，不同步远端，不生成真实暗盘。
const sketches = (() => {
  const coord = (i, n) => 'ABCDEFGHIJ'[i % n] + (Math.floor(i / n) + 1);
  function grid(n, kind, render, rows = n) {
    const cells = Array.from({ length: n * rows }, (_, i) => render(i)).join('');
    const board = `<div class="board sample ${kind}" style="--cols:${n}">${cells}</div>`;
    if (!['radar','mines','grass'].includes(kind)) return board;
    const labels = offset => Array.from({ length: n }, (_, i) => `<span>${offset ? i+1 : 'ABCDEFGHIJ'[i]}</span>`).join('');
    return `<div class="coordinates"><div aria-hidden="true">${labels(false)}</div><div aria-hidden="true">${labels(true)}</div>${board}</div>`;
  }
  const tile = (i, label, inside, cls, enabled) =>
    `<button data-pick="${i}" aria-label="${label}" class="${cls}" ${enabled ? '' : 'disabled'}>${inside}</button>`;
  const marked = (i, pick) => i === pick ? ' selected' : '';
  const side = p => p > 0 ? 'red' : 'blue';
  const distance = (a, b, n) => Math.max(Math.abs(a % n - b % n), Math.abs(Math.floor(a/n) - Math.floor(b/n)));

  function planes(pick, done) {
    const heads = [2, 17, 63];
    const body = heads.flatMap(h => [8,9,10,11,12,20,29,30,31].map(d => h + d));
    const hit = i => heads.includes(i) ? '击毁' : body.includes(i) ? '命中' : '未中';
    const shots = [10, 22, 24, 42, 54, 55, 66, 89];
    const board = grid(10, 'radar', i => {
      const shot = shots.includes(i) || (done && i === pick);
      const mark = shot ? { '击毁': icon('planes'), '命中': '×', '未中': '·' }[hit(i)] : '';
      return tile(i, coord(i, 10) + (shot ? hit(i) : ''), mark, (shot ? 'shot' : '') + marked(i, pick), !shot && !done);
    });
    return { board, scores: ['我方 3 架', `敌方 ${done && heads.includes(pick) ? 2 : 3} 架`],
      hint: pick == null ? '选择敌方空域的一个坐标' : `${coord(pick, 10)} · ${done ? hit(pick) + (heads.includes(pick) ? '一架飞机' : '') : '锁定目标'}`, label: '确认轰炸' };
  }

  function banqi(pick, done) {
    const pieces = '車士相帥炮兵馬兵仕卒砲將象卒馬卒兵相車炮傌卒士車象兵傌仕卒砲兵車';
    const reds = [0,2,3,4,5,7,8,16,17,18,19,20,25,26,27,30];
    const shown = [2,5,6,10,13,17,19,24,26,29];
    const board = grid(4, 'dark-chess', i => {
      const open = shown.includes(i) || (done && i === pick);
      const color = reds.includes(i) ? 'red' : 'blue';
      return tile(i, coord(i, 4) + (open ? pieces[i] : '暗子'), open ? pieces[i] : '',
        (open ? 'face ' + color : 'back') + marked(i, pick), !done && !open);
    }, 8);
    return { board, scores: ['红方 16', '蓝方 16'], hint: pick == null ? '挑一枚暗子翻开' :
      `${coord(pick, 4)} · ${done ? `翻出${reds.includes(pick) ? '红' : '蓝'}${pieces[pick]}，轮到蓝方` : '准备翻子'}`, label: '确认翻开' };
  }

  function mines(pick, done) {
    const bombs = [2, 7, 12, 17, 23, 28, 30, 42, 49, 54, 59];
    const known = [0,1,8,9,10,16,17,18,19,23,24,25,26,31,32,33,34,39,46,47,53,54,55,61,62,63];
    const number = i => bombs.filter(b => distance(i, b, 8) === 1).length;
    const found = done && bombs.includes(pick);
    const board = grid(8, 'mines', i => {
      const open = known.includes(i) || (done && i === pick), bomb = bombs.includes(i);
      const value = bomb ? icon('mines') : number(i) || '';
      const color = bomb ? (i === 23 || i === 54 ? 'blue' : 'red') : 'n' + number(i);
      return tile(i, coord(i,8) + (open ? bomb ? '地雷' : `附近 ${number(i)} 雷` : ''), open ? value : '',
        (open ? 'open ' + color : '') + marked(i, pick), !open && !done);
    });
    return { board, scores: [`红方 ${found ? 2 : 1}`, '蓝方 2'], hint: pick == null ? '选一格找雷，先找到 6 颗获胜' :
      `${coord(pick,8)} · ${!done ? '准备探查' : found ? '找到地雷，红方继续' : `周围 ${number(pick)} 雷，换蓝方`}`, label: '确认探查' };
  }

  function ice(pick, done) {
    const choices = [24, 30, 31, 32, 38];
    const holes = [0, 4, 9, 11, 14, 18, 26, 27, 35, 36, 39, 47];
    const collided = done && pick === 24;
    const red = done && !collided ? pick : 31, blue = done && !collided ? 24 : 17;
    if (red !== 31) holes.push(31);
    if (blue !== 17) holes.push(17);
    const board = grid(7, 'ice', i => {
      const color = i === red ? 'red' : i === blue ? 'blue' : '';
      const cls = holes.includes(i) ? 'hole' : color || (!done && choices.includes(i) ? 'target' : '');
      return tile(i, i === 31 ? '站稳' : coord(i, 7), color ? icon('ice') : collided && i === 24 ? '×' : '',
        cls + marked(i, pick), !done && choices.includes(i));
    });
    return { board, scores: ['红企鹅', '蓝企鹅'], hint: done ? (collided ? '争抢同一格，双方留在原地' : '蓝方向下滑，离开的冰格碎裂') :
      pick == null ? '选相邻冰格滑行，点自己站稳' : pick === 31 ? '原地站稳' : `滑向 ${coord(pick, 7)}`, label: '锁定并揭晓' };
  }

  function duel(pick, done) {
    const moves = ['普攻','重击','格挡','闪避','蓄力'];
    const cost = ['−1','−2','+1','−1','+2'];
    const redLife = done ? [3,3,4,5,3][pick] : 5, blueLife = done ? [4,3,5,4,5][pick] : 5;
    const fighter = (color, sprite, hp, energy, move) => `<div class="fighter ${color}"><strong>${move}</strong>${icon(sprite)}
      <span>生命 ${hp}　体力 ${energy}</span></div>`;
    const board = `<div class="arena">${fighter('red', 6, redLife, done ? [2,1,4,2,4][pick] : 3, pick == null ? '待选择' : moves[pick])}
      <b>VS</b>${fighter('blue', 4, blueLife, done ? 1 : 3, done ? '重击' : '已锁定')}</div>
      <div class="moves">${moves.map((m,i) => tile(i, m, `${m}<small>体力 ${cost[i]}</small>`, marked(i,pick), !done)).join('')}</div>`;
    return { board, scores: ['小虎', '灰狼'], hint: done ? ['双方命中','双方重击','挡住 1 点伤害','闪避并反击！','蓄力时遭到重击'][pick] : '同时出招，猜猜对手的选择', label: '锁定并揭晓' };
  }

  function pasture(pick, done) {
    const sheep = { 0:-1, 6:1, 15:1, 16:-1, 18:-1, 22:-1, 25:-1, 30:1, 33:1, 37:-1, 42:1, 48:-1 };
    const jump = pick != null && distance(30, pick, 7) === 2;
    const neighbors = Object.keys(sheep).map(Number).filter(i => pick != null && sheep[i] < 0 && distance(i, pick, 7) === 1);
    if (done) {
      if (jump) delete sheep[30];
      sheep[pick] = 1;
      neighbors.forEach(i => sheep[i] = 1);
    }
    const board = grid(7, 'grass', i => {
      const near = distance(30, i, 7);
      const valid = !done && !sheep[i] && i !== 24 && near <= 2;
      const type = sheep[i] ? side(sheep[i]) : i === 24 ? 'rock' : valid ? near === 1 ? 'target' : 'jump' : '';
      return tile(i, coord(i,7) + (valid ? near === 1 ? '繁殖' : '跳跃' : ''), sheep[i] ? icon('pasture') : '',
        type + (!done && i === 30 ? ' source' : '') + marked(i, pick) + (neighbors.includes(i) ? ' convert' : ''), valid);
    });
    const red = Object.values(sheep).filter(p => p === 1).length;
    return { board, scores: [`红方 ${red}`, `蓝方 ${Object.keys(sheep).length - red}`], hint: pick == null ? '从 C5 出发：圆点繁殖，方框跳跃' :
      `${jump ? '跳跃' : '繁殖'}至 ${coord(pick,7)} · ${done ? '已' : '可'}转化 ${neighbors.length} 只`, label: jump ? '确认跳跃' : '确认繁殖' };
  }
  return { planes, banqi, mines, ice, duel, pasture };
})();
