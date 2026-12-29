"""Android acceptance for the three classic games; reuses the disposable AVD driver."""
import argparse
from contextlib import ExitStack
import os
from pathlib import Path
import re
import shutil
import sys
import tempfile

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parents[4] / '.claude/skills/run-my-board-games'))
from driver import (APP, APK, Device, DriverError, Sdk, bounds, configure_relay,
                    invite_from_game, pair, poll, text, turn_order)

GAMES = {'jungle': ('斗兽棋', '移动'), 'boxes': ('点格棋', '画线'), 'kalah': ('播棋', '播种')}
OUTCOMES = {'你赢了', '对手赢了', 'AI 赢了', '这局和了'}


def position(device, game, minimum=0):
    """Inspect the same turn, step number and accessibility targets in one frame."""
    def ready():
        nodes = {text(n): n for n in device.nodes() if text(n)}
        if nodes.keys() & OUTCOMES:
            return nodes
        if '轮到你' + GAMES[game][1] in nodes and any(
                int(m[1]) >= minimum for t in nodes if (m := re.fullmatch(r'第 (\d+) 手', t))):
            return nodes
    return poll(f'{device.name} {game} 第 {minimum} 手后可行动或结算', ready, 60)


def tap(device, *targets):
    commands = []
    for node in targets:
        left, top, right, bottom = bounds(node)
        commands.append(f'input tap {(left + right) // 2} {(top + bottom) // 2}')
    device.adb('shell', '; sleep 0.18; '.join(commands))


def target(nodes, label):
    return next(n for t, n in nodes.items() if t.split('，')[0] == label)


def play(device, game, nodes, move, *, button=False):
    if game == 'jungle':
        source, dest = move.split('-')
        tap(device, target(nodes, source))
        node = target(nodes, dest)
    else:
        node = target(nodes, move)
    if button:
        tap(device, node)
        if device.click_scrolled('确认' + GAMES[game][1]):
            device.scroll_to_top()
    else:
        tap(device, node, node)


def advance_animal(device, nodes, visits):
    # Ask the board for legal targets instead of duplicating capture and river rules here.
    def distance(cell):
        return int(cell[1]) + abs(ord(cell[0]) - ord('D')) + visits.get(cell, 0) * 3
    animals = [t[:2] for t in nodes if re.match(r'[A-G][1-9]，.*红方.+级', t)]
    for cell in sorted(animals, key=distance):
        tap(device, target(nodes, cell))
        options = {text(n)[:2]: n for n in device.nodes() if re.search('，可移动|，可吃子|，可跳河', text(n))}
        if options:
            visits[cell] = visits.get(cell, 0) + 1
            node = options[min(options, key=distance)]
            tap(device, node, node)
            return
    raise DriverError('未找到能行动的己方动物')


def finish_solo(device, game, nodes):
    visits = {}
    for _ in range(80):
        if nodes.keys() & OUTCOMES:
            return
        step = next(int(m[1]) for t in nodes if (m := re.fullmatch(r'第 (\d+) 手', t)))
        if game == 'jungle':
            advance_animal(device, nodes, visits)
        else:
            pattern = r'^[A-E]\d至[A-E]\d[横竖]边，未占' if game == 'boxes' else r'^红坑\d，[1-9]\d*粒'
            node = next(n for t, n in nodes.items() if re.match(pattern, t))
            tap(device, node, node)
        nodes = position(device, game, step + 1)
    raise DriverError(f'{game} 未在试打预算内自然结算')


def solo(a):
    a.wait_offline()
    for game, (title, _) in GAMES.items():
        for level in ('简单', '普通', '困难'):
            a.click_scrolled(title)
            a.wait_text(title + '棋桌')
            a.click_scrolled('人机对战')
            a.click(level)
            a.click_scrolled('开始对局')
            nodes = position(a, game)
            if '人机 · ' + level not in nodes or '第 0 手' not in nodes:
                raise DriverError('难度或初始手数不正确')
            a.screenshot(f'{game}-{level}.png')
            move = {'jungle': 'C7-D7', 'boxes': 'A1至B1横边', 'kalah': '红坑3'}[game]
            play(a, game, nodes, move, button=True)
            if game == 'kalah':
                again = position(a, game, 1)
                if '第 1 手' not in again:
                    raise DriverError('末粒进仓后没有继续播种')
                play(a, game, again, '红坑1')
            nodes = position(a, game, 3 if game == 'kalah' else 2)
            if level == '简单':
                finish_solo(a, game, nodes)
            else:
                a.resign()
                a.wait_text('AI 赢了')
            a.screenshot(f'{game}-{level}-result.png')
            a.click_scrolled('回游戏列表')
            print(f'通过：{title} · {level} 离线开局、应手、结算', flush=True)
    a.wait_offline()


def sequence(game):
    if game == 'jungle':
        line = ('G7-F7 E3-D3 F7-F6 D3-D4 G9-G8 D4-D5 G8-G7 A1-A2 G7-G6 A2-A1 G6-G5 '
                'A3-B3 G5-D5 B3-B4 D5-D4 B4-C4 D4-D3 C4-C5 D3-D2 C5-B5 D2-D1')
        return [(i % 2, move) for i, move in enumerate(line.split())]
    if game == 'kalah':
        return [(pit // 7, ('红' if pit < 7 else '蓝') + f'坑{pit % 7 + 1}')
                for pit in (2, 0, 7, 1, 2, 8, 9, 0, 10, 0, 11, 0, 12)]
    # Draw all horizontal edges, then each row of verticals. After the first
    # vertical in a row the other player takes four boxes in succession.
    horizontal = [f'{a}{y}至{b}{y}横边' for y in range(1, 6) for a, b in zip('ABCD', 'BCDE')]
    return [(i % 2, edge) for i, edge in enumerate(horizontal)] + [
        (((y - 1) + int(col != 'A')) % 2, f'{col}{y}至{col}{y+1}竖边')
        for y in range(1, 5) for col in 'ABCDE']


def reconnect(a, b, step):
    pid = b.adb('shell', 'pidof', APP).strip()
    b.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
    a.wait_text('正在重新连接', 35)
    b.start()
    if b.adb('shell', 'pidof', APP).strip() != pid:
        raise DriverError('重连时进程已退出')
    for device in (a, b):
        device.wait_text(f'第 {step} 手', 45)
        device.wait_text('已连接', 45)


def online(a, b, friend):
    for game, (title, verb) in GAMES.items():
        a.click_scrolled(title)
        a.wait_text(title + '棋桌')
        invite_from_game(a, friend)
        b.click('接受邀请')
        sides = turn_order(a, b, '轮到你' + verb)
        line = sequence(game)
        for i, (side, move) in enumerate(line):
            player = sides[side]
            nodes = position(player, game, i)
            if f'第 {i} 手' not in nodes:
                raise DriverError(f'{title} 双端手数不符')
            if i == 1:
                player.screenshot(f'{game}-online.png')
            if i == 22 and game == 'boxes':
                reconnect(a, b, i)
                nodes = position(player, game, i)
            play(player, game, nodes, move, button=i == 0)
        reason = {'jungle': '占领兽穴', 'boxes': '方格已围完，红方 8 格，蓝方 8 格。',
                  'kalah': '清盘后，红仓 34 粒，蓝仓 14 粒。'}[game]
        for side, device in enumerate(sides):
            device.wait_text('这局和了' if game == 'boxes' else ('你赢了', '对手赢了')[side])
            device.wait_text(f'对局结束 · 第 {len(line)} 手')
            device.wait_text(reason)
            device.screenshot(f'{game}-{device.name}-result.png')
            device.click_scrolled('回游戏列表')
        print(f'通过：{title} 好友邀请和 {len(line)} 手自然结算', flush=True)
        a.click_scrolled(title)
        a.click_scrolled('创建邀请码房间')
        room = a.share_code('分享邀请码')
        if not room.startswith('QJ-G2.' + game + '.'):
            raise DriverError('房间游戏标识有误')
        b.click_scrolled('输入游戏邀请码')
        b.enter_code(room)
        b.click('加入对局')
        turn_order(a, b, '轮到你' + verb)
        b.resign()
        a.wait_text('你赢了')
        b.wait_text('对手赢了')
        for device in (a, b):
            device.click_scrolled('回游戏列表')
        print(f'通过：{title} 邀请码开局与认输', flush=True)


def main(solo_case=solo, online_case=online, suite='classics', description=__doc__):
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument('mode', choices=('solo', 'online'))
    args = parser.parse_args()
    offline = args.mode == 'solo'
    address = os.environ.get('QIJIAN_TEST_RELAY', '')
    if not offline and not re.fullmatch(r'https://(?:[A-Za-z0-9.-]+|\[[0-9A-Fa-f:]+\])(?::[0-9]{1,5})?/?', address):
        parser.error('联机验收需要 QIJIAN_TEST_RELAY 指定 HTTPS 中继')
    out = Path(tempfile.mkdtemp(prefix=f'qijian-{suite}-'))
    print(f'结果目录：{out.as_posix()}', flush=True)
    sdk = Sdk()
    sdk.build()
    with ExitStack() as stack:
        stage = Path(stack.enter_context(tempfile.TemporaryDirectory(prefix='mbg-apk-')))
        apk = shutil.copyfile(APK, stage / 'test.apk')
        a = Device(sdk, 'a', out)
        a.launch(stack, apk, offline=offline)
        if offline:
            solo_case(a)
        else:
            b = Device(sdk, 'b', out)
            b.launch(stack, apk)
            for device in (a, b):
                configure_relay(device, address)
            friend = pair(a, b)
            for device in (a, b):
                device.click('游戏')
            online_case(a, b, friend)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main()
