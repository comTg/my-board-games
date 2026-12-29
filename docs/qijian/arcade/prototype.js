(() => {
  'use strict';
  const groups = ['经典棋局', '暗藏玄机', '棋间原创'];
  const games = {
    jungle: ['斗兽棋', '占领对方兽穴，或让对手无子可走。',
      '点己方动物，再点目标格。可吃同级或更弱的动物，陆地上鼠吃象、象不能吃鼠。',
      '象 8　狮 7　虎 6　豹 5\n狼 4　狗 3　猫 2　鼠 1',
      '仅鼠可入河，不能跨岸吃子。狮虎可直跳过河，途中有鼠则不能跳。',
      '不能进己穴。进入敌方陷阱后不能主动吃子，也会被任何敌子吃掉。三次重复或满 256 手和棋。'],
    boxes: ['点格棋', '连线围格子，最后占格多的一方获胜。',
      '点两点之间的横线或竖线，确认后画上这条边。', '补完第四条边就拿下方格，并且必须继续画。一条边最多能同时得到两格。16 格分完即结算。'],
    kalah: ['播棋', '把更多种子收进自己的仓库。',
      '红方选下排向右播，蓝方选上排向左播。拿起一坑种子，沿逆时针每坑撒一粒，跳过对方的仓。',
      '最后一粒进己仓可以再走。若最后落在己方空坑，且正对面有种子，便将两坑一起收进仓。',
      '一侧清空立刻结束。另一侧的种子归其所有，比仓内总数。'],
    planes: ['炸飞机', '从命中点找出机头，先击毁 3 架飞机获胜。',
      '轮流轰炸一个新坐标。小点代表未中，叉代表命中机身，命中机头则击毁。每架飞机从头到尾有 1、5、1、3 格，可朝四个方向。',
      '演示：只看敌方空域。试试 C1，或在叉号附近找另一个命中点。'],
    banqi: ['翻翻棋', '翻开棋子，吃光对手或让对方无路可走。',
      '首翻确定阵营。每手可以翻一子或走一子，明子正交一步，同级或大吃小，兵能吃帅，帅不能吃兵。炮要隔一子吃明敌。',
      '演示：点一枚紫色暗子，确认后看它的身份。'],
    mines: ['双人扫雷', '雷区共 11 颗雷，先找到 6 颗获胜。',
      '数字是周围八格的雷数，包含已经发现的雷。探到安全格就换手，找到雷得一分并继续。',
      '演示：试探 C1，观察分数和回合提示。'],
    ice: ['冰湖对决', '同时滑行，让对方先掉进冰洞。',
      '点相邻冰格滑行或点自己站稳。争同一格或互换时都不动。撞上站稳者会向后反弹一格，落水或出界即负。离开且没人接替的冰格会碎裂。',
      '演示：蓝企鹅会向下滑，试试抢中间那格。'],
    duel: ['像素决斗', '同时出招，先把对手的生命打到零。',
      '普攻打 1，重击打 2。格挡免普攻、抵消 1 点重击伤害并回 1 体力。闪避躲重击并反击 1 点，但怕普攻。蓄力回 2 体力，上限 4。',
      '演示：对方已锁定重击，比较格挡和闪避。'],
    pasture: ['草地争夺战', '扩张羊群，终局时羊多的一方获胜。',
      '相邻格繁殖，距离两格可跳跃但不保留起点。落点周围八格的敌羊全变成己方。不能落在石头上。',
      '演示：已选中红方 C5 的羊，试着跳到 D3。']
  };
  const puzzles = {
    jungle: ['标准开局', '小鼠吃象', '狮虎跳河', '一步夺穴'],
    boxes: ['标准开局', '一线收两格'],
    kalah: ['标准开局', '进仓再播']
  };
  const hints = { jungle: ['', '选 A4 的鼠，吃掉上方的象', '试试让左侧的虎越河', '让猫进入上方兽穴'],
    boxes: ['', '补上第一行正中间的竖边'], kalah: ['', '点下排最右一坑，再播一轮'] };
  const ids = Object.keys(games);
  const shelf = document.getElementById('shelf');
  const screen = document.getElementById('screen');
  const sheet = document.getElementById('sheet');
  const { coord, animal, water, den, trap, name } = classics;
  const color = n => n > 0 ? 'red' : 'blue';
  const action = (key, title, style = '', disabled = false) =>
    `<button type="button" class="${style}" data-action="${key}" ${disabled ? 'disabled' : ''}>${title}</button>`;
  const repeat = (n, draw) => Array.from({ length: n }, (_, i) => draw(i)).join('');
  let id, history, from, pick, done, notice, difficulty = 1;
  const current = () => history.at(-1);
  function catalog() {
    return groups.map((group, page) => `<section class="batch"><h2><span>0${page+1}</span>${group}</h2>
      <div class="sleeve">${ids.slice(page*3, page*3+3).map(key => `<a class="cart" href="#${key}" ${key === id ? 'aria-current="page"' : ''}>
        <i aria-hidden="true"></i>${icon(key)}<strong>${games[key][0]}</strong></a>`).join('')}</div></section>`).join('');
  }
  function clear() { from = pick = null; done = false; notice = ''; }
  function restart(scene = 0) {
    if (sheet.open) sheet.close();
    clear();
    history = classics[id] ? [classics[id].create(scene)] : [];
    render();
  }
  function navigate() {
    const key = location.hash.slice(1);
    id = ids.includes(key) ? key : 'jungle';
    shelf.innerHTML = catalog();
    document.title = `${games[id][0]} · 棋间新游试玩`;
    restart();
  }
  function modal(title, body) {
    sheet.innerHTML = `<header><h2 id="sheet-title">${title}</h2><button data-action="close" aria-label="关闭">${icon('close')}</button></header>${body}`;
    if (!sheet.open) sheet.showModal();
    sheet.scrollTop = 0;
  }
  function details() {
    modal('游戏详情', `<div class="stamp">${icon(id)}<div><h3>${games[id][0]}</h3><p>${games[id][1]}</p></div></div>
      <div class="choices">${action('ai', '离线人机', 'primary')}${action('friend', '好友开局')}</div>
      <p class="note">开局流程预览 · 不运行 AI，不发送真实邀请</p>`);
  }
  function seeRules() {
    modal(games[id][0] + ' · 规则', games[id].slice(1).map(t => `<p class="rule">${t}</p>`).join('') +
      (id === 'jungle' ? `<div class="legend">${icon('home')} 兽穴 ${icon('trap')} 陷阱 <i></i> 河流</div>` : '') + action('close', '继续试玩', 'primary'));
  }
  function scenes() {
    modal('选择局面', `<div class="choices">${puzzles[id].map((t,i) => action('scene:' + i, t + (i === current().scene ? ' · 当前' : ''))).join('')}</div>`);
  }
  function setup() {
    modal('离线人机 · 难度预览', `<div class="levels">${['简单','普通','困难'].map((t,i) => action('level:' + i, t, difficulty === i ? 'active' : '')).join('')}</div>
      ${action('preview', '预览棋桌', 'primary')}<p class="note">仅展示难度选择，进入${classics[id] ? '同屏双人' : '单步演示'}。</p>`);
  }
  function online() {
    modal('好友开局 · 流程预览', `<div class="choices">${action('invite', '邀请好友', 'primary')}${action('room', '创建邀请码房间')}${action('join', '输入游戏邀请码')}</div><p class="note">本地演示，不会连接中继。</p>`);
  }
  function friendFlow(mode) {
    const [title, text, label] = {
      invite: ['邀请好友', '小方 · 演示好友', '模拟接受邀请'],
      room: ['演示房间', '示例邀请码　QJ-DEMO', '模拟好友加入'],
      join: ['凭码加入', '已填入示例码　QJ-DEMO', '模拟加入房间']
    }[mode];
    modal(title, `<p class="rule">${text}</p>${action('preview', label, 'primary')}<p class="note">进入${classics[id] ? '同屏双人' : '单步演示'}，不会真实联机。</p>`);
  }

  function jungle(s) {
    const targets = classics.moves(s, from);
    const board = `<div class="board jungle">${repeat(63, i => {
      const p = s.board[i];
      const terrain = den(i) ? 'den' : trap(i) ? 'trap' : water(i) ? 'water' : 'lawn';
      const label = coord(i) + (p ? name(Math.sign(p)) + animal(p) + Math.abs(p) : '') +
        (den(i) ? '兽穴' : trap(i) ? '陷阱' : water(i) ? '河' : '') + (targets.includes(i) ? '可走' : '');
      const classes = [terrain, i === from ? 'source' : '', i === pick ? 'selected' : '', s.last.includes(i) ? 'last' : '',
        targets.includes(i) ? p ? 'take' : 'target' : ''].join(' ');
      const piece = p ? `<span class="piece ${color(p)}">${icon(Math.abs(p))}<b>${Math.abs(p)}</b></span>` : '';
      const ground = den(i) ? `<span class="${color(den(i))}">${icon('home')}</span>` : trap(i) ? icon('trap') : '';
      return `<button class="${classes}" data-pick="${i}" aria-label="${label}" title="${label}" ${s.result ? 'disabled' : ''}>${ground}${piece}</button>`;
    })}</div>`;
    let hint = s.scene && !s.step ? hints[id][s.scene] : '请选择一只动物';
    if (from != null) {
      const target = pick == null ? (targets.length ? '选择落点' : '没有合法落点') :
        `→ ${coord(pick)}${s.board[pick] ? '　吃' + animal(s.board[pick]) : den(pick) ? '　进穴' : ''}`;
      hint = `${animal(s.board[from])} ${coord(from)}　${target}`;
    }
    const count = n => s.board.filter(p => Math.sign(p) === n).length;
    return { board, scores: [`红方 ${count(1)}`, `蓝方 ${count(-1)}`], hint, label: '确认移动' };
  }
  function boxes(s) {
    const preview = pick == null ? s : classics.boxes.play(s, pick);
    const place = (x,y) => `style="grid-column:${x+1};grid-row:${y+1}"`;
    const board = `<div class="board boxes">${repeat(16, i => {
      const owner = preview.cells[i];
      return `<div ${place(2*(i%4)+1, 2*Math.floor(i/4)+1)} class="box ${owner ? color(owner) : ''} ${owner && !s.cells[i] ? 'ghost' : ''}">${owner ? icon('boxes') : ''}</div>`;
    })}${repeat(40, i => {
      const h = i < 20, j = h ? i : i-20, cols = h ? 4 : 5;
      const x = j % cols, y = Math.floor(j / cols);
      const owner = s.edges[i];
      return `<button data-pick="${i}" aria-label="第${y+1}行第${x+1}${h ? '横' : '竖'}边" ${place(x*2+Number(h), y*2+Number(!h))}
        class="edge ${h ? 'across' : 'down'} ${owner ? color(owner) : pick === i ? 'selected' : ''}" ${owner ? 'disabled' : ''}></button>`;
    })}${repeat(25, i => `<i ${place(i%5*2, Math.floor(i/5)*2)}></i>`)}</div>`;
    const count = n => s.cells.filter(p => p === n).length;
    const hint = pick != null ? (preview.result ? `可围住 ${preview.gain} 格，本手结算` :
      preview.gain ? `可围住 ${preview.gain} 格，再走一手` : '确认后换手') :
      s.gain ? `拿下 ${s.gain} 格，继续画` : s.scene && history.length === 1 ? hints[id][s.scene] : '点两点之间的线段';
    return { board, scores: [`红方 ${count(1)}`, `蓝方 ${count(-1)}`], hint, label: '确认画线' };
  }
  function kalah(s) {
    const preview = pick == null ? s : classics.kalah.play(s, pick);
    function pit(i) {
      const store = i === 6 || i === 13;
      const active = !store && !s.result && classics.own(i, s.turn) && s.pits[i];
      const amount = s.pits[i];
      const cls = `${store ? 'store' : 'pit'} ${i < 7 ? 'red' : 'blue'} ${i === pick ? 'selected' : ''} ${preview.end === i ? 'end' : ''}`;
      return `<button class="${cls}" data-pick="${i}" aria-label="${i < 7 ? '红' : '蓝'}${store ? '仓' : '坑' + (i%7+1)}，${amount} 粒" ${active ? '' : 'disabled'}>
        <span>${repeat(Math.min(8, amount), () => '<i></i>')}</span><b>${amount}</b></button>`;
    }
    const board = `<div class="board kalah"><div class="track blue">← 蓝方</div><div class="wood">
      ${pit(13)}${repeat(6, i => pit(12-i))}${pit(6)}${repeat(6, i => pit(i))}</div><div class="track red">红方 →</div></div>`;
    let hint = s.scene && !s.step ? hints[id][s.scene] : '选择己方有种子的坑';
    if (pick != null) hint = `播 ${s.pits[pick]} 粒 · ` + (preview.result ? '本手清盘' : preview.captured ? `收取 ${preview.captured} 粒` : preview.turn === s.turn ? '进仓再播' : '末粒落在黄框');
    else if (s.end === 6 || s.end === 13) hint = '末粒进仓，再播一次';
    else if (s.captured) hint = `上手收取 ${s.captured} 粒`;
    return { board, scores: [`红仓 ${s.pits[6]}`, `蓝仓 ${s.pits[13]}`], hint, label: '确认播种' };
  }
  const tables = { jungle, boxes, kalah };

  function render() {
    const s = current(), finished = s?.result;
    const { board, scores, hint, label } = s ? tables[id](s) : sketches[id](pick, done);
    const selected = from != null || pick != null;
    const focus = screen.contains(document.activeElement) ? document.activeElement : null;
    const step = !s ? '单步演示' : finished ? '已结束' : `第 ${s.step + 1} 手`;
    const left = s ? action('undo', icon('undo') + '悔棋', '', history.length < 2) : action('restart', icon('reset') + '重置');
    const right = finished ? action('again', '再来一局', 'primary') : done ? action('restart', '再试一次', 'primary') :
      s && !selected ? action('scenes', icon('play') + (s.scene ? '切换局面' : '试个残局'), 'primary') : action('confirm', label, 'primary', pick == null);
    screen.innerHTML = `<header class="top">${action('details', icon('back') + '详情')}<h1>${games[id][0]}</h1>${action('rules', icon('book') + '规则')}</header>
      <div class="pad"><div class="score"><b class="red ${s?.turn === 1 && !finished ? 'turn' : ''}">${scores[0]}</b><small>${step}</small>
        <b class="blue ${s?.turn === -1 && !finished ? 'turn' : ''}">${scores[1]}</b></div>
      <div class="field">${board}</div>
      <div class="info"><div role="status" class="${finished ? 'result' : ''}">${finished ||
        (s ? `<b class="${color(s.turn)}">${name(s.turn)}</b>` : '') + (notice || hint)}</div>
        ${s ? `<button aria-label="重开与练习局面" title="重开与练习局面" data-action="scenes">${icon('reset')}</button>` : ''}</div>
      <div class="controls">${left}${right}</div></div>`;
    if (focus) {
      const key = focus.hasAttribute('data-pick') ? 'pick' : 'action';
      const same = screen.querySelector(`[data-${key}="${focus.dataset[key]}"]:enabled`);
      const next = same || (!finished && screen.querySelector('[data-pick]:enabled')) ||
        screen.querySelector('.controls .primary:enabled');
      next?.focus({ preventScroll: true });
    }
  }
  function explainMove(s, i) {
    if (from == null) return '先选择自己的动物';
    const rank = Math.abs(s.board[from]);
    if (den(i) === s.turn) return '不能进入自己的兽穴';
    if (water(i) && rank > 1) return '只有鼠能下水';
    const step = Math.sign(i - from) * (from % 7 === i % 7 ? 7 : 1);
    if (rank >= 6 && rank <= 7 && water(from + step) &&
        (from % 7 === i % 7 || Math.floor(from / 7) === Math.floor(i / 7))) {
      for (let j = from + step; water(j); j += step) {
        if (s.board[j]) return '河里有鼠挡路，不能跳';
      }
    } else if (Math.abs(i - from) !== 7 && !(Math.abs(i - from) === 1 && Math.floor(i / 7) === Math.floor(from / 7))) {
      return '请选标记的落点';
    }
    if (s.board[i]) {
      if (trap(from) === -s.turn) return '在敌方陷阱里不能吃子';
      if (water(i) !== water(from)) return '不能跨岸吃子';
      return `${animal(s.board[from])}不能吃${animal(s.board[i])}`;
    }
    return '请选标记的落点';
  }
  function select(i) {
    if (done || current()?.result) return;
    notice = '';
    if (id === 'jungle') {
      const s = current();
      if (Math.sign(s.board[i]) === s.turn) {
        from = from === i ? null : i;
        pick = null;
        return render();
      }
      if (!classics.moves(s, from).includes(i)) {
        pick = null;
        notice = explainMove(s, i);
        return render();
      }
    }
    if (pick === i && current()) return confirmPick();
    pick = i;
    render();
  }
  function confirmPick() {
    if (pick == null || done) return;
    if (current()) {
      const s = current();
      const next = id === 'jungle' ? classics.jungle.play(s, from, pick) : classics[id].play(s, pick);
      if (s !== next) history.push(next);
      clear();
    } else done = true;
    render();
  }
  document.addEventListener('click', e => {
    if (e.target === sheet) {
      const box = sheet.getBoundingClientRect();
      if (e.clientX < box.left || e.clientX > box.right || e.clientY < box.top || e.clientY > box.bottom) sheet.close();
    }
    if (e.target.closest('.cart')) { sheet.close(); return; }
    const button = e.target.closest('button');
    if (!button || button.disabled) return;
    if (button.hasAttribute('data-pick')) return select(Number(button.dataset.pick));
    const [key, index] = button.dataset.action.split(':');
    switch (key) {
      case 'switch': modal('切换卡带', catalog()); break;
      case 'details': details(); break;
      case 'rules': seeRules(); break;
      case 'close': sheet.close(); break;
      case 'scenes': scenes(); break;
      case 'scene': restart(Number(index)); break;
      case 'again': restart(current().scene); break;
      case 'restart': restart(); break;
      case 'ai': setup(); break;
      case 'level': difficulty = Number(index); setup(); break;
      case 'friend': online(); break;
      case 'room': case 'join': case 'invite': friendFlow(key); break;
      case 'preview': restart(); break;
      case 'undo': if (history.length > 1) history.pop(); clear(); render(); break;
      case 'confirm': confirmPick(); break;
    }
  });
  window.addEventListener('hashchange', navigate);
  navigate();
})();
