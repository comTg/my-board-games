(() => {
  'use strict';
  const $ = selector => document.querySelector(selector);
  const view = $('#view'), modal = $('#modal');
  const N = 15, LETTERS = 'ABCDEFGHIJKLMNO', CENTER = 112;
  const names = ['松间', '栖木'], pairCodes = ['PAIR-M7K4-6QP2', 'PAIR-T8W2-5LR7'];
  const scenes = [
    ['games', '游戏列表'], ['detail', '游戏详情'], ['friends', '好友列表'], ['pair', '添加好友'],
    ['pair-confirm', '确认配对'], ['sent', '等待接受'], ['received', '收到邀请'], ['room-code', '邀请码房间'],
    ['match', '正在对局'], ['sync', '重连状态'], ['result', '对局结算'],
  ];
  const icon = id => `<svg class="icon" aria-hidden="true"><use href="#i-${id}"/></svg>`;
  const mark = '<span class="app-mark">' + icon('logo') + '</span>';
  const act = (action, value) => `data-action="${action}"${value === undefined ? '' : ` data-value="${value}"`}`;
  const btn = (text, action, { value, kind = 'outline', image, disabled = false, full = false } = {}) =>
    `<button type="button" class="btn ${kind}${full ? ' full' : ''}" ${act(action, value)}${disabled ? ' disabled' : ''}>${image ? icon(image) : ''}${text}</button>`;
  const iconBtn = (image, label, action, value, badge = false) => `<button type="button" class="icon-button" aria-label="${label}" ${act(action, value)}>${icon(image)}${badge ? '<span class="badge-dot"></span>' : ''}</button>`;
  const tag = (text, tone = '') => `<span class="tag ${tone}">${text}</span>`;
  const heading = (title, info) => `<section class="page-heading"><h1>${title}</h1>${info ? `<p class="meta">${info}</p>` : ''}</section>`;
  const actions = (...list) => `<div class="actions">${list.join('')}</div>`;
  const banner = (text, warm = false, image = 'link') => `<p class="banner${warm ? ' warm' : ''}">${icon(image)}<span>${text}</span></p>`;
  const art = (kind = 'gomoku') => `<span class="mini-board ${kind}-art" aria-hidden="true">${(kind === 'gomoku' ? ['black', 'black', 'black', 'white', 'white'] : ['white', 'black', 'black', 'white']).map(t => `<i class="stone ${t}"></i>`).join('')}</span>`;
  const row = (title, info, image, action, value) => `<button class="card card-button link-row" ${act(action, value)}><span class="link-mark">${icon(image)}</span><span class="grow"><strong>${title}</strong><span class="meta">${info}</span></span>${icon('next')}</button>`;
  const avatar = player => `<span class="avatar" data-person="${player}" aria-hidden="true">${names[player][0]}</span>`;
  const coord = i => LETTERS[i % N] + (Math.floor(i / N) + 1);
  const fresh = () => ({ page: 'games', cursor: CENTER, candidate: null });
  let side, phones, paired, pairRequest, invite, game, network, roomSeries = 0, expiredRoom, toastTimer;

  function reset(pair = true) {
    side = 0; phones = [fresh(), fresh()]; paired = pair; pairRequest = null; invite = null; game = null;
    network = { reachable: true, match: 'online' }; expiredRoom = null;
  }
  const phone = () => phones[side];
  const peer = () => 1 - side;
  const playing = () => game && !game.result;
  const readyToMove = () => playing() && network.match === 'online' && game.turn === side && !game.pending;
  const friendState = () => game && !game.result ? '对局中' : network.reachable ? '在线' : '暂不可达';
  const incoming = () => invite?.mode === 'direct' && invite.to === side && ['sent','opening'].includes(invite.state);
  const seatColor = p => p === game.host ? '黑' : '白';
  const stoneClass = p => seatColor(p) === '黑' ? 'black' : 'white';

  function announce(text) { $('#announcer').textContent = text; }
  function toast(text) {
    const box = $('#toast'); box.textContent = text; box.hidden = false;
    clearTimeout(toastTimer); toastTimer = setTimeout(() => { box.hidden = true; }, 2300);
  }
  function show(page, focus = true) {
    phone().page = page;
    render();
    if (window.matchMedia('(max-width: 760px)').matches) window.scrollTo(0,0);
    if (focus) {
      const title = view.querySelector('h1') || $('#appbar .app-title');
      if (title) { title.tabIndex = -1; title.focus({ preventScroll: true }); }
    }
  }
  function showDialog(title, body, buttons) {
    modal.innerHTML = `<h2 id="dialog-title">${title}</h2>${body}${buttons}`;
    modal.setAttribute('aria-labelledby', 'dialog-title');
    if (!modal.open) modal.showModal();
    modal.querySelector('button')?.focus();
  }
  function person(player, caption, badge = '') {
    return `<div class="person">${avatar(player)}<span class="grow"><strong>${names[player]}</strong><span class="meta">${caption}</span></span>${badge}</div>`;
  }
  function empty(title, info, image, button = '') {
    return `<section class="card center-card"><span class="emblem">${icon(image)}</span><h2>${title}</h2><p class="meta">${info}</p>${button}</section>`;
  }

  function gameList() {
    return `${heading('游戏', '挑一款游戏，约好友下一盘。')}
      <section class="hero"><div class="hero-copy"><p class="eyebrow">01 / 好友棋桌</p><h2>五子棋</h2><p class="meta">黑白落子，五颗连成一线。</p>${btn('进入棋桌', 'nav', {value:'detail', image:'next'})}</div>${art()}</section>
      <div class="section-title row"><h2>更多游戏</h2><span class="meta">下一款</span></div>
      <button class="card card-button row game-row" ${act('reversi')}>${art('reversi')}<span class="grow"><strong>黑白棋</strong><br><span class="meta">翻转棋子，占据更多格子</span></span>${tag('筹备中','quiet plain')}</button>
      <div class="section-title row"><h2>加入好友房间</h2></div>
      ${row('输入游戏邀请码', '不用先配对，也能下一盘', 'link', 'nav', 'join-code')}`;
  }
  function detail() {
    return `<section class="hero"><div class="hero-copy"><p class="eyebrow">GOMOKU / 双人对局</p><h2>五子棋</h2><p class="meta">十五路棋盘 · 自由规则</p>${btn('查看规则','rules',{image:'book'})}</div>${art()}</section>
      <div class="section-title row"><h2>和好友开局</h2></div>
      <div class="stack">${paired ? `<section class="card">${person(peer(),'已配对好友', tag(friendState(), network.reachable ? '' : 'quiet'))}</section>` : `<p class="meta">还没有配对好友。你可以先添加好友，也可以创建临时房间。</p>`}
      ${paired ? btn('邀请 ' + names[peer()], 'send', {kind:'primary', full:true, image:'mail', disabled:!network.reachable || Boolean(playing())}) : btn('添加好友','nav',{value:'pair',kind:'primary',full:true,image:'plus'})}
      ${row('创建邀请码房间', '分享给好友，加入后直接开局', 'share', 'create-room')}
      ${row('输入游戏邀请码', '加入好友已经创建的房间', 'link', 'nav', 'join-code')}</div>`;
  }
  function friends() {
    return `${heading('好友', '配对后，可以直接邀请对方下棋。')}
      ${paired ? `<div class="stack"><section class="card">${person(peer(),'已配对设备',tag(friendState(), network.reachable ? '' : 'quiet'))}</section>
      ${btn('邀请玩五子棋','send',{kind:'primary',image:'mail',disabled:!network.reachable || Boolean(playing())})}
      ${row('管理配对','查看配对身份或解除配对','link','nav','friend-detail')}
      <p class="meta">「暂不可达」也可能是好友切到了后台，不一定是网络故障。</p></div>`
      : empty('还没有配对好友','把配对码分享给好友，双方确认后就能互相邀请。','friends',btn('添加好友','nav',{value:'pair',kind:'primary',image:'plus'}))}
      ${pairRequest ? `<div class="section-title"><h2>待确认</h2></div>${row('查看配对请求','双方确认后才保存配对','link','nav','pair-confirm')}` : ''}`;
  }
  function pairing() {
    return `${heading('添加好友','配对码用于保存好友关系，不会开始游戏。')}
      <div class="sheet"><section class="card stack"><h2>我的配对码</h2><p class="meta">好友在「添加好友」中输入这串码。</p><code class="code">${pairCodes[side]}</code>
      ${actions(btn('复制','copy',{value:'pair',image:'copy'}),btn('分享配对码','share',{value:'pair',image:'share',kind:'secondary'}))}</section>
      <section class="card"><form id="pair-form" class="sheet" novalidate><label class="field">对方的配对码<input name="code" required spellcheck="false" autocapitalize="characters" autocomplete="off" maxlength="2048" placeholder="粘贴或输入配对码" aria-describedby="form-error"></label>
      <p class="error" id="form-error" role="alert" hidden></p><button class="btn primary full" type="submit">请求配对 ${icon('next')}</button></form></section></div>`;
  }
  function pairConfirm() {
    const waiting = pairRequest?.confirmed[side];
    if (!pairRequest) return paired ? `${heading('配对成功','已保存这位好友，可以邀请下棋。')}
      <div class="stack"><section class="card">${person(peer(),'已配对',tag('配对成功'))}</section>${btn('前往好友列表','nav',{value:'friends',kind:'primary',full:true})}</div>`
      : `${heading('配对未完成','对方可能已经取消了请求。')}${btn('返回添加好友','nav',{value:'pair',kind:'primary'})}`;
    return `${heading(waiting ? '等待好友确认' : '确认配对','只有双方确认后，才会保存这台设备。')}
      <div class="stack"><section class="card pair-card"><div class="pair-stamp"><div>${avatar(side)}<strong>${names[side]}</strong><span class="meta">你</span></div><span class="pair-link" aria-hidden="true">${icon('link')}</span><div>${avatar(peer())}<strong>${names[peer()]}</strong><span class="meta">对方设备</span></div></div>
      <div class="row pair-caption"><span class="meta">对方设备尾号 · ${pairCodes[peer()].slice(-4)}</span>${tag(waiting ? '你已确认' : '待确认','plain')}</div></section>
      ${banner(waiting ? '等好友也确认后，就能从好友列表邀请。' : '确认这是你认识的好友，再保存这台设备。')}
      ${actions(btn('取消配对','cancel-pair'),btn(waiting ? '已确认' : '确认是好友','confirm-pair',{kind:'primary',disabled:waiting}))}</div>`;
  }
  function friendDetail() {
    return `${heading('配对详情','配对仅保存在这台设备上。')}
    <div class="stack">${paired ? `<section class="card">${person(peer(),'设备标识尾号 · ' + pairCodes[peer()].slice(-4),tag(friendState(),network.reachable?'':'quiet'))}</section>
      ${btn('解除配对','unpair',{kind:'danger',full:true})}` : btn('添加好友','nav',{value:'pair',kind:'primary'})}</div>`;
  }
  function inviteCenter() {
    const current = invite && (invite.from === side || invite.to === side);
    const pending = current && ['sending','sent','opening'].includes(invite.state);
    const title = pending ? (invite.mode === 'code' ? '邀请码房间' : invite.from === side ? '发出的五子棋邀请' : '收到五子棋邀请') : '上一次邀请';
    return `${heading('邀请','查看发出和收到的好友邀请。')}
      <div class="stack">${playing() ? row('返回当前对局',network.match === 'online' ? '继续这盘五子棋' : '查看棋盘与重连状态','games','nav','match') : ''}
      ${current ? row(title, inviteLabel(), 'mail', 'nav', invite.mode === 'code' && invite.from === side && pending ? 'room-code' : 'invite')
      : empty('暂时没有邀请','挑一款游戏，就可以邀请好友开局。','mail',btn('看看游戏','nav',{value:'games',kind:'secondary'}))}</div>`;
  }
  function inviteLabel() {
    return { sending:'正在发送', sent:'已送达 · 等待接受', opening:'正在开局', started:'已开局', expired:'邀请已过期', cancelled:'已取消邀请', declined:'好友拒绝了邀请', failed:'邀请未送达', busy:'好友正在忙' }[invite?.state] ?? '';
  }
  function invitePage() {
    if (!invite || (invite.from !== side && invite.to !== side)) return inviteCenter();
    const outgoing = invite.from === side;
    const pending = ['sending','sent','opening'].includes(invite.state);
    const title = invite.state === 'sent' ? (outgoing ? '等待好友接受' : '收到五子棋邀请') : invite.state === 'declined' && !outgoing ? '已拒绝邀请' : inviteLabel();
    const controls = invite.state === 'opening' ? '' : pending && outgoing ? btn('取消邀请','cancel-invite',{full:true})
      : pending ? actions(btn('拒绝','decline'),btn('接受邀请','accept',{kind:'primary'}))
      : invite.state === 'started' && game ? btn('查看棋局','nav',{value:'match',kind:'primary',full:true})
      : actions(btn('回邀请列表','nav',{value:'invites'}), ...(outgoing && paired ? [btn('重新邀请','send',{kind:'primary',disabled:!network.reachable || Boolean(playing())})] : []));
    const subtitle = invite.state === 'sent' ? (outgoing ? '对方回应后，棋桌会自动打开。' : `${names[invite.from]} 想和你下一盘。`) : invite.state === 'opening' ? '正在准备双方的棋盘。' : '';
    return `${heading(title, subtitle)}
      <section class="invitation"><div class="invite-summary">${art()}<div><p class="eyebrow">GOMOKU / 好友对局</p><h2>五子棋</h2><p class="meta">${names[outgoing ? invite.to ?? peer() : invite.from]} · 自由规则</p></div></div>
      <p class="meta small-rule">${outgoing ? '你执黑先行，好友执白。' : '好友执黑先行，你执白。'}</p>
      ${pending ? banner(invite.state === 'sent' ? (outgoing ? '已送达。对方接受后才会开局。' : '接受后会直接进入棋盘。') : inviteLabel() + '…',false,'clock') : ''}
      ${invite.state === 'sent' ? `<p class="meta" data-timer></p>` : ''}${controls}</section>`;
  }
  function roomCode() {
    if (!invite || invite.mode !== 'code' || invite.from !== side || invite.state !== 'sent') return invitePage();
    return `${heading('等待好友加入','把游戏邀请码发给好友。这不会自动保存配对。')}
      <section class="invitation"><div class="invite-summary">${art()}<div><h2>五子棋房间</h2><p class="meta">好友加入后开始 · 你执黑</p></div></div>
      <code class="code">${invite.code}</code><p class="meta" data-timer></p>
      ${actions(btn('复制','copy',{value:'game',image:'copy'}),btn('分享邀请码','share',{value:'game',kind:'secondary',image:'share'}))}
      ${btn('取消房间','cancel-invite',{kind:'ghost',full:true})}</section>`;
  }
  function joinCode() {
    return `${heading('加入好友房间','输入好友分享的游戏邀请码；配对码不能用于开局。')}
    <section class="card"><form id="join-form" class="sheet" novalidate><label class="field">游戏邀请码<input name="code" required spellcheck="false" autocapitalize="characters" autocomplete="off" maxlength="2048" placeholder="粘贴或输入邀请码" aria-describedby="form-error"></label>
    <p class="error" id="form-error" role="alert" hidden></p><button class="btn primary full" type="submit">加入对局 ${icon('next')}</button></form></section>`;
  }

  function board() {
    const xs = [...LETTERS].map(x => `<span>${x}</span>`).join('');
    const ys = Array.from({length:N}, (_,i) => `<span>${i + 1}</span>`).join('');
    const cells = game.board.map((owner,i) => {
      const x = i % N, y = Math.floor(i / N), star = x === 7 && y === 7 || [3,11].includes(x) && [3,11].includes(y);
      const picked = phone().candidate === i, latest = game.last === i;
      const edge = `${x === 0 ? ' left' : ''}${x === 14 ? ' right' : ''}${y === 0 ? ' top' : ''}${y === 14 ? ' bottom' : ''}`;
      const label = `${coord(i)}，${owner === null ? picked ? '已预选' : '空位' : seatColor(owner) + '子'}${latest ? '，最近一手' : ''}`;
      const piece = owner !== null ? `<span class="stone ${stoneClass(owner)}"></span>` : picked ? '<span class="picked"></span>' : star ? '<span class="star"></span>' : '';
      return `<button type="button" class="cell${edge}" ${act('cell',i)} tabindex="${phone().cursor === i ? 0 : -1}" aria-label="${label}">${piece}${latest ? '<span class="last"></span>' : ''}</button>`;
    }).join('');
    let win = '';
    if (game.result?.line) {
      const pos = index => `${(index % N) * 10 + 5},${Math.floor(index / N) * 10 + 5}`;
      win = `<svg class="winline" viewBox="0 0 150 150" aria-hidden="true"><polyline points="${pos(game.result.line[0])} ${pos(game.result.line.at(-1))}" fill="none" stroke="#a04f34" stroke-linecap="round" stroke-width="1.5"/></svg>`;
    }
    return `<div class="board-frame"><div class="board-grid"><div class="axis x" aria-hidden="true">${xs}</div><div class="axis y" aria-hidden="true">${ys}</div><div class="board" role="group" aria-label="15 乘 15 棋盘，方向键选点，回车预选">${cells}${win}</div></div></div>`;
  }
  function match() {
    if (!game) return `${heading('暂无对局','邀请好友开始一盘五子棋。')}${btn('返回游戏','nav',{value:'games',kind:'primary'})}`;
    const result = game.result, failed = network.match === 'failed', disconnected = network.match !== 'online';
    const candidate = phone().candidate;
    const title = result ? result.winner === null ? '这局和了' : result.winner === side ? '你赢了' : '好友赢了'
      : failed ? '暂时无法连接' : disconnected ? '正在重新连接' : game.turn === side ? '轮到你落子' : '轮到好友落子';
    const badge = result ? tag('已结束','plain') : tag(failed ? '未连接' : disconnected ? '重连中' : '已连接',disconnected?'warm':'');
    const seats = [game.host,1-game.host].map(p => `<div class="seat${!result&&game.turn===p?' active':''}"><span class="stone ${stoneClass(p)}" aria-hidden="true"></span><span><strong>${names[p]} · ${seatColor(p)}</strong><br><span class="meta">${!result&&game.turn===p?(p===side?'你 · 当前回合':'好友 · 当前回合'):p===side?'你':'好友'}</span></span></div>`).join('');
    const helper = result ? result.reason === 'line' ? `${seatColor(result.winner)}棋连成五子或以上。` : result.reason === 'resign' ? `${names[1-result.winner]}已认输。` : '棋盘已满，双方均未连成五子。'
      : failed ? '棋盘停在最后一次确认的局面，不计胜负。' : disconnected ? '保留当前局面，连接恢复前不能落子。'
      : game.pending?.owner === side ? `等待确认 <strong>${coord(candidate)}</strong>`
      : candidate !== null ? `已选 <strong>${coord(candidate)}</strong>，可以重选` : game.last === null ? '黑棋先行，点交叉点预选。' : `第 ${game.ply} 手 · ${seatColor(game.board[game.last])}子 <strong>${coord(game.last)}</strong>`;
    const controls = result ? `<div class="game-actions">${btn('回游戏列表','nav',{value:'games'})}${btn('再约一局','rematch',{kind:'primary'})}</div>`
      : failed ? `<div class="game-actions">${btn('返回大厅','leave')}${btn('重新连接','retry-game',{kind:'primary'})}</div>`
      : `<div class="game-actions">${btn('认输','resign-dialog',{kind:'ghost',image:'flag',disabled:disconnected||Boolean(game.pending)})}${btn(game.pending?.owner === side ? '正在确认…' : candidate === null ? '确认落子' : '确认 ' + coord(candidate),'move',{kind:'primary',disabled:candidate===null||!readyToMove()})}</div>`;
    return `<section class="game-view"><div class="match-title"><h1>${title}</h1>${badge}</div><div class="seats">${seats}</div>${board()}<p class="move-help">${helper}</p>${controls}</section>`;
  }

  const top = { games:'游戏', friends:'好友', invites:'邀请' };
  const pages = { games:gameList, detail, friends, pair:pairing, 'pair-confirm':pairConfirm, 'friend-detail':friendDetail,
    invites:inviteCenter, invite:invitePage, 'room-code':roomCode, 'join-code':joinCode, match };
  const labels = { detail:'棋桌', pair:'添加好友', 'pair-confirm':'配对', 'friend-detail':'配对管理', invite:'好友邀请', 'room-code':'邀请码房间', 'join-code':'加入房间', match:'五子棋' };
  const backPages = { detail:'games', pair:'friends', 'pair-confirm':'friends', 'friend-detail':'friends', invite:'invites', 'room-code':'invites', 'join-code':'games', match:'games' };
  function currentScene() {
    let page = phone().page;
    if (page === 'match') return game?.result ? 'result' : network.match !== 'online' ? 'sync' : 'match';
    if (page === 'invite') return invite?.from === side ? 'sent' : 'received';
    return page;
  }
  function render() {
    const page = phone().page;
    const focusedScene = currentScene();
    $('#scenes').innerHTML = scenes.map(([id,label],i) => `<button class="scene" ${act('scene',id)}${focusedScene===id?' aria-current="true"':''}><span>${String(i + 1).padStart(2,'0')}</span>${label}</button>`).join('');
    document.querySelectorAll('.device-switch button').forEach(el => el.setAttribute('aria-pressed', Number(el.dataset.value) === side));
    $('#appbar').innerHTML = top[page]
      ? `<span class="app-brand">${mark}棋间</span>${iconBtn('mail',incoming()?'邀请，有新消息':'查看邀请','nav','invites',incoming())}`
      : `${iconBtn('back','返回','nav',backPages[page])}<p class="app-title">${labels[page]}</p>${page === 'match' ? iconBtn('more','棋局操作','game-menu') : page !== 'invite' && incoming() ? iconBtn('mail','收到新邀请','nav','invite',true) : '<span class="appbar-spacer"></span>'}`;
    view.dataset.page = page;
    view.innerHTML = pages[page]();
    $('#tabs').innerHTML = top[page] ? Object.entries(top).map(([id,label],i) => `<button type="button" class="tab" ${act('nav',id)}${page===id?' aria-current="page"':''}><span class="tab-icon">${icon(['games','friends','mail'][i])}${id==='invites'&&incoming()?'<span class="badge-dot"></span>':''}</span>${label}${id==='invites'&&incoming()?'<span class="sr-only">有新消息</span>':''}</button>`).join('') : '';
    const external = [];
    if (page === 'pair' && !paired) external.push(['fill-pair','填入好友演示配对码']);
    if (page === 'join-code' && invite?.mode === 'code' && invite.from !== side && invite.state === 'sent') external.push(['fill-game','填入演示游戏邀请码']);
    if (page === 'friends' && paired && !playing()) external.push(['presence', network.reachable?'模拟好友离线':'模拟好友在线']);
    if (page === 'invite' && invite?.state === 'sent') {
      external.push(['expire','模拟邀请过期']);
      if (invite.mode === 'direct' && invite.from === side) external.push(['busy','模拟好友忙']);
    }
    if (page === 'match' && playing()) {
      external.push(['connection',network.match === 'online' ? '模拟断线' : '模拟恢复连接']);
      if (network.match === 'reconnecting') external.push(['fail-connection','模拟重连失败']);
    }
    $('#demo-actions').innerHTML = external.map(([action,text]) => `<button ${act(action)}>${text}</button>`).join('');
    timer();
  }

  function createInvite(mode, state = 'sent') {
    const code = mode === 'code' ? `GAME-9WNT-${String(++roomSeries).padStart(4,'0')}` : null;
    return { mode, state, from: side, to: mode === 'direct' ? peer() : null, code, end: Date.now() + (mode === 'code' ? 300000 : 30000) };
  }
  function timer() {
    if (invite?.state !== 'sent') return;
    const seconds = Math.max(0, Math.ceil((invite.end - Date.now()) / 1000));
    if (!seconds) { endInvite('expired'); return; }
    const time = $('[data-timer]');
    if (time) time.textContent = invite.mode === 'code'
      ? `演示邀请码 · 剩余 ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2,'0')} · 仅能使用一次`
      : `剩余 ${seconds} 秒`;
  }
  function endInvite(state) {
    if (!invite || !['sending','sent'].includes(invite.state)) return;
    invite.state = state;
    if (invite.mode === 'code') expiredRoom = invite.code;
    if (phone().page === 'room-code') phone().page = 'invite';
    if (phone().page === 'join-code') announce(inviteLabel()); else render();
  }
  function canInvite() {
    if (playing()) { toast('先结束当前对局。'); return false; }
    if (invite && ['sending','sent','opening'].includes(invite.state)) {
      if (invite.from === side || invite.to === side) show(invite.mode === 'code' && invite.from === side ? 'room-code' : 'invite');
      return false;
    }
    return true;
  }
  function sendInvite() {
    if (!paired) { show('pair'); return; }
    if (!network.reachable || !canInvite()) return;
    const current = invite = createInvite('direct','sending');
    show('invite');
    setTimeout(() => {
      if (invite !== current || current.state !== 'sending') return;
      current.state = network.reachable ? 'sent' : 'failed';
      current.end = Date.now() + 30000;
      if (!['pair','join-code'].includes(phone().page)) render();
      announce(inviteLabel());
    },360);
  }
  function startGame(host) {
    game = { host, turn:host, board:Array(N*N).fill(null), ply:0, last:null, result:null };
    network.match = 'online';
    phones.forEach(p => { p.page = 'match'; p.cursor = CENTER; p.candidate = null; });
  }
  function acceptInvite() {
    if (invite.state !== 'sent' || invite.to !== side) return;
    if (Date.now() >= invite.end) { endInvite('expired'); return; }
    const current = invite;
    current.state = 'opening';
    show('invite');
    setTimeout(() => {
      if (invite !== current || current.state !== 'opening') return;
      current.state = 'started';
      if (current.mode === 'code') expiredRoom = current.code;
      startGame(current.from);
      show('match'); announce('五子棋已开始，黑棋先行。');
    },550);
  }
  function clearError(form, text) {
    const error = form.querySelector('#form-error'), input = form.elements.code;
    error.textContent = text; error.hidden = !text;
    if (text) { input.setAttribute('aria-invalid','true'); input.focus(); }
    else input.removeAttribute('aria-invalid');
  }
  function submit(form) {
    const code = form.elements.code.value.trim().toUpperCase();
    if (form.id === 'pair-form') {
      if (!code) return clearError(form,'请输入好友的配对码。');
      if (code === pairCodes[side]) return clearError(form,'这是你的配对码，请输入对方的。');
      if (code !== pairCodes[peer()]) return clearError(form,code.startsWith('GAME-')?'这是游戏邀请码，请在「加入好友房间」使用。':'无法识别这串演示配对码。');
      if (paired) return clearError(form,'已配对。首版只保存一台好友设备。');
      if (!pairRequest) pairRequest = { confirmed:[false,false] };
      phones[peer()].page = 'pair-confirm';
      show('pair-confirm');
    } else {
      if (!code) return clearError(form,'请输入好友的游戏邀请码。');
      if (code.startsWith('PAIR-')) return clearError(form,'这是配对码，请到「好友」中添加好友。');
      if (code === expiredRoom) return clearError(form,'邀请码已使用、已过期或房间已取消。');
      if (invite?.mode !== 'code' || code !== invite.code || invite.state !== 'sent') return clearError(form,'找不到这间房，请核对邀请码。');
      if (side === invite.from) return clearError(form,'不能加入自己的房间。');
      if (Date.now() >= invite.end) { endInvite('expired'); return clearError(form,'邀请码已过期，请让好友重新创建。'); }
      invite.to = side;
      acceptInvite();
    }
  }
  function shareOrCopy(button) {
    const type = button.dataset.value;
    const code = type === 'pair' ? pairCodes[side] : invite?.code;
    if (!code) return;
    if (button.dataset.action === 'share') {
      showDialog(type === 'pair'?'分享配对码':'分享游戏邀请码', `<p class="meta">原型模拟系统分享，不会向任何人发送消息。</p><code class="code">${code}</code>`,actions(btn('关闭','close'), btn('复制','copy',{value:type,kind:'primary'})));
      return;
    }
    if (!navigator.clipboard?.writeText) { selectCode(); return; }
    navigator.clipboard.writeText(code).then(() => toast('已复制到剪贴板'),selectCode);
  }
  function selectCode() {
    const code = (modal.open ? modal : view).querySelector('.code');
    if (!code) return;
    const range = document.createRange(); range.selectNodeContents(code);
    const selection = getSelection(); selection.removeAllRanges(); selection.addRange(range);
    toast('已选中邀请码，可手动复制');
  }

  function winLine(index, owner) {
    for (const [dx,dy] of [[1,0],[0,1],[1,1],[1,-1]]) {
      const line = [index];
      for (const sign of [-1,1]) for (let k=1;k<N;k++) {
        const x=index%N+dx*k*sign,y=Math.floor(index/N)+dy*k*sign;
        if (x<0||x>=N||y<0||y>=N||game.board[y*N+x]!==owner) break;
        if (sign<0) line.unshift(y*N+x); else line.push(y*N+x);
      }
      if (line.length >= 5) return line;
    }
    return null;
  }
  function place(index, owner) {
    if (!playing() || game.turn !== owner || game.board[index] !== null) return false;
    game.board[index] = owner; game.last = index; game.ply++;
    const line = winLine(index, owner);
    if (line) game.result = { winner:owner, reason:'line', line };
    else if (game.ply === N*N) game.result = { winner:null, reason:'draw' };
    else game.turn = 1 - owner;
    return true;
  }
  const getCell = i => view.querySelector(`.cell[data-value="${i}"]`);
  function cursor(index) {
    getCell(phone().cursor).tabIndex = -1;
    phone().cursor = index;
    getCell(index).tabIndex = 0;
    getCell(index).focus({preventScroll:true});
  }
  function pick(index) {
    if (!readyToMove() || game.board[index] !== null) {
      cursor(index);
      announce(!readyToMove() ? '当前不能落子。' : coord(index) + ' 已有棋子。');
      return;
    }
    phone().cursor = index; phone().candidate = index;
    render(); cursor(index);
    announce('已预选 '+coord(index)+'，请确认落子。');
  }
  function playMove() {
    const index = phone().candidate;
    if (!readyToMove() || index === null || game.board[index] !== null) return;
    const current = game, pending = current.pending = { owner:side };
    render(); cursor(index);
    setTimeout(() => {
      if (game !== current || current.pending !== pending) return;
      current.pending = null;
      phones[pending.owner].candidate = null;
      if (!place(index,pending.owner) || phone().page !== 'match') return;
      if (game.result) show('match'); else { render(); if (side === pending.owner) cursor(index); }
      announce(game.result ? '对局结束。' + view.querySelector('h1').textContent : '已确认落子 '+coord(index)+'。');
    }, 380);
  }
  function connection(state) {
    network.match = state;
    game.pending = null;
    phones.forEach(p => { p.candidate = null; });
    show('match'); announce(view.querySelector('h1').textContent);
  }
  function jump(scene) {
    reset(!['pair','pair-confirm'].includes(scene));
    if (scene === 'pair-confirm') pairRequest = {confirmed:[false,false]};
    if (['sent','received','room-code'].includes(scene)) {
      invite = createInvite(scene === 'room-code' ? 'code' : 'direct');
      if (scene === 'received') side = 1;
      show(scene === 'room-code' ? 'room-code' : 'invite'); return;
    }
    if (['match','sync','result'].includes(scene)) {
      startGame(0);
      const steps = scene === 'result' ? [110,96,111,97,112,98,113,114+15,114] : [112,97,113,127,98,128,84,100];
      steps.forEach((index,j) => place(index,j%2));
      phone().cursor = CENTER;
      if (scene === 'sync') network.match = 'reconnecting';
      show('match'); return;
    }
    show(scene);
  }

  document.addEventListener('submit', event => {
    if (!event.target.matches('#pair-form,#join-form')) return;
    event.preventDefault(); submit(event.target);
  });
  document.addEventListener('input', event => {
    const form = event.target.closest('#pair-form,#join-form');
    if (form) clearError(form,'');
  });
  document.addEventListener('keydown', event => {
    if (!event.target.matches('.cell')) return;
    const moves = {ArrowLeft:[-1,0],ArrowRight:[1,0],ArrowUp:[0,-1],ArrowDown:[0,1]};
    const d = moves[event.key];
    if (!d) return;
    event.preventDefault();
    const i = Number(event.target.dataset.value), clamp = n => Math.max(0,Math.min(N-1,n));
    cursor(clamp(i%N+d[0])+clamp(Math.floor(i/N)+d[1])*N);
  });
  document.addEventListener('click', event => {
    const el = event.target.closest('[data-action]');
    if (!el || el.disabled) return;
    const action = el.dataset.action, val = el.dataset.value;
    switch(action) {
      case 'nav': show(val); break;
      case 'close': modal.close(); break;
      case 'device': {
        if (side === Number(val)) break;
        side = Number(val);
        if (incoming() && phone().page === 'games') phone().page = 'invite';
        render(); announce('已切换到设备 ' + (side===0?'A':'B') + '，' + names[side]); break;
      }
      case 'scene': jump(val); break;
      case 'reversi': showDialog('黑白棋 · 筹备中','<p class="meta">在 8 × 8 棋盘上夹住并翻转对方的棋子。下一款游戏将沿用好友、配对与邀请流程；当前不可开局。</p>',btn('知道了','close',{kind:'primary',full:true})); break;
      case 'rules': showDialog('五子棋规则','<p class="meta">15 × 15 棋盘。黑先白后，无禁手。率先在横、竖或斜向连成五颗或更多棋子获胜。棋盘下满且无人连五为和局。</p>',btn('知道了','close',{kind:'primary',full:true})); break;
      case 'copy': case 'share': shareOrCopy(el); break;
      case 'fill-pair': case 'fill-game': {
        const form = view.querySelector('form');
        const input = form.elements.code;
        input.value = action === 'fill-pair' ? pairCodes[peer()] : invite.code;
        clearError(form,''); input.focus(); break;
      }
      case 'confirm-pair':
        if (!pairRequest) break;
        pairRequest.confirmed[side] = true;
        if (pairRequest.confirmed.every(Boolean)) { paired = true; pairRequest = null; }
        show('pair-confirm'); break;
      case 'cancel-pair': pairRequest = null; show('friends'); break;
      case 'unpair': showDialog('解除配对？','<p class="meta">解除后，不能再直接邀请这位好友。之后可以重新配对。</p>',actions(btn('保留配对','close'),btn('解除配对','do-unpair',{kind:'danger'}))); break;
      case 'do-unpair': modal.close(); paired = false; if (invite?.mode === 'direct') endInvite('cancelled'); show('friends'); break;
      case 'presence': network.reachable = !network.reachable; render(); break;
      case 'send': sendInvite(); break;
      case 'rematch': if (paired) sendInvite(); else if (canInvite()) { invite = createInvite('code'); show('room-code'); } break;
      case 'create-room': if (canInvite()) { invite = createInvite('code'); show('room-code'); } break;
      case 'cancel-invite': endInvite('cancelled'); break;
      case 'decline': endInvite('declined'); break;
      case 'expire': endInvite('expired'); break;
      case 'busy': endInvite('busy'); break;
      case 'accept': acceptInvite(); break;
      case 'cell': pick(Number(val)); break;
      case 'move': playMove(); break;
      case 'resign-dialog': showDialog('确认认输？','<p class="meta">好友将赢得这盘棋。确认后不能撤销。</p>',actions(btn('继续下棋','close'),btn('确认认输','resign',{kind:'danger'}))); break;
      case 'resign': if (playing() && network.match === 'online') { modal.close(); game.result = {winner:peer(),reason:'resign'}; phones.forEach(p=>{p.candidate=null;}); show('match'); } break;
      case 'connection': connection(network.match === 'online' ? 'reconnecting' : 'online'); break;
      case 'fail-connection': connection('failed'); break;
      case 'retry-game': connection('reconnecting'); break;
      case 'leave': show('games'); break;
      case 'game-menu': showDialog('棋局操作','<p class="meta">回到游戏列表不会判负。可从「邀请」返回当前对局。</p>',actions(btn('继续','close'),btn('回游戏列表','leave-match',{kind:'secondary'}))); break;
      case 'leave-match': modal.close(); show('games'); break;
    }
  });
  reset(); render();
  setInterval(timer,250);
})();
