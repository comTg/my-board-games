"""Android acceptance for Ice, Duel and Pasture using only visible positions and controls."""
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
from classics import APP, DriverError, OUTCOMES, invite_from_game, main, poll, reconnect, tap, turn_order
from hidden import check_logs, frame, tiles

GAMES = {'ice': '冰湖对决', 'duel': '像素决斗', 'pasture': '草地争夺战'}


def step(nodes):
    return next((int(m[1]) for t in nodes if (m := re.search(r'第 (\d+) (?:手|回合)$', t))), -1)


def ready(device, game, n):
    def probe():
        nodes = frame(device)
        if nodes.keys() & OUTCOMES:
            return nodes
        prompt = {'轮到你扩张'} if game == 'pasture' else {'选择你的行动', '对手已锁定'}
        if step(nodes) >= n and nodes.keys() & prompt:
            return nodes
    return poll(f'{device.name} {game} 第 {n} 手或回合可操作', probe, 55)


def lock(device, game, nodes, move):
    if game == 'ice':
        node = tiles(nodes, 7)[move][1]
    else:
        node = next(v for k, v in nodes.items() if k.splitlines()[0] == move)
    device.tap(node)
    if device.click_scrolled('锁定行动'):
        device.scroll_to_top()


def expand(device, nodes, source, dest):
    grid = tiles(nodes, 7)
    tap(device, grid[source][1], grid[dest][1], grid[dest][1])


def distance(a, b):
    return max(abs(a // 7 - b // 7), abs(a % 7 - b % 7))


def solo_move(device, game, nodes):
    if game == 'duel':
        energy = next(int(m[1]) for t in nodes if (m := re.match(r'生命 \d · 体力 (\d)', t)))
        lock(device, game, nodes, ('蓄力', '普攻')[energy] if energy < 2 else '重击')
        return
    board = {i: label for i, (label, _) in tiles(nodes, 7).items()}
    red = [i for i, t in board.items() if t.startswith('红方')]
    blue = [i for i, t in board.items() if t.startswith('蓝方')]
    if game == 'ice':
        r, b = red[0], blue[0]
        choices = [i for i, t in board.items() if t != '冰洞' and
                   abs(i % 7 - r % 7) + abs(i // 7 - r // 7) == 1]
        target = min(choices, key=lambda i: abs(i % 7 - b % 7) + abs(i // 7 - b // 7), default=r)
        lock(device, game, nodes, target)
    else:
        options = [(s, i) for s in red for i, t in board.items() if t == '草地' and distance(s, i) <= 2]
        def score(pair):
            s, dest = pair
            return 2 * sum(distance(dest, b) == 1 for b in blue) + (distance(s, dest) == 1), -min(distance(dest, b) for b in blue)
        expand(device, nodes, *max(options, key=score))


def solo(a):
    a.wait_offline()
    for game, title in GAMES.items():
        first = 0 if game == 'pasture' else 1
        for level in ('简单', '普通', '困难'):
            a.click_scrolled(title)
            a.wait_text(title + '棋桌')
            a.click_scrolled('人机对战')
            a.click(level)
            a.click_scrolled('开始对局')
            nodes = ready(a, game, first)
            if step(nodes) != first or '人机 · ' + level not in nodes:
                raise DriverError('开局难度或手数不符')
            if level == '简单':
                a.screenshot(f'{game}-opening.png')
            while not nodes.keys() & OUTCOMES:
                n = step(nodes)
                solo_move(a, game, nodes)
                # ready() already waits for our turn or a result. A blocked opponent adds no ply.
                nodes = ready(a, game, n + 1)
                if game == 'pasture' and not nodes.keys() & OUTCOMES and step(nodes) == n + 1:
                    if '蓝方无路，自动跳过' not in nodes:
                        raise DriverError('草地只增加一手却没有跳过提示')
                if level != '简单':
                    a.screenshot(f'{game}-{level}.png')
                    break
            if level == '简单':
                a.screenshot(f'{game}-solo-result.png')
                unit = '手' if game == 'pasture' else '回合'
                print(f'{title} 第 {step(nodes)} {unit}自然结束', flush=True)
                if a.click_scrolled('再来一局'):
                    a.scroll_to_top()
                ready(a, game, first)
            a.resign()
            a.wait_text('AI 赢了')
            check_logs(a)
            a.click_scrolled('回游戏列表')
            print(f'通过：{title} · {level} 离线应手和结算', flush=True)
    a.wait_offline()


def locked_resume(a, b, game):
    b.wait_text('已锁定，等待对手')
    a.wait_text('对手已锁定')
    b.screenshot(f'{game}-locked.png')
    pid = b.adb('shell', 'pidof', APP).strip()
    b.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
    a.wait_text('正在重新连接', 35)
    b.start()
    if b.adb('shell', 'pidof', APP).strip() != pid:
        raise DriverError('锁定期间对局进程已退出')
    for device in (a, b):
        device.wait_text('已连接', 55)
        device.wait_text('第 1 回合')
    b.wait_text('已锁定，等待对手')
    a.wait_text('对手已锁定')


def play_online(a, b, game):
    if game == 'pasture':
        sides = turn_order(a, b, '轮到你扩张')
        line = [(6, 4), (0, 2), (4, 3), (48, 46), (42, 44), (46, 39), (44, 38)]
        for i, move in enumerate(line):
            if i == 2:
                reconnect(a, b, i)
            device = sides[i % 2]
            expand(device, ready(device, game, i), *move)
        return sides, '一方羊群清零，红方 7 只，蓝方 0 只。', len(line)
    red = a if '你 · 红方' in ready(a, game, 1) else b
    sides = (red, b if red is a else a)
    if game == 'ice':
        line = [(24, 17), (17, 17)]
        reason = '红方撞上站稳的蓝方，反弹落水。'
    else:
        line = [('重击', '蓄力'), ('普攻', '蓄力'), ('蓄力', '蓄力'), ('重击', '蓄力')]
        reason = '蓝方生命归零。'
    for n, moves in enumerate(line, 1):
        # Guest locks first and backgrounds. Alternate order to exercise both exchange paths.
        for device in ((b, a) if n % 2 else (a, b)):
            nodes = ready(device, game, n)
            if step(nodes) != n:
                raise DriverError('两端回合数不一致')
            lock(device, game, nodes, moves[sides.index(device)])
            if n == 1 and device is b:
                locked_resume(a, b, game)
    return sides, reason, len(line)


def online(a, b, friend):
    for game, title in GAMES.items():
        a.click_scrolled(title)
        a.wait_text(title + '棋桌')
        invite_from_game(a, friend)
        b.click('接受邀请')
        sides, reason, count = play_online(a, b, game)
        shared = []
        for side, device in enumerate(sides):
            device.wait_text(('你赢了', '对手赢了')[side ^ (game == 'ice')])
            unit = '手' if game == 'pasture' else '回合'
            device.wait_text(f'对局结束 · 第 {count} {unit}')
            device.wait_text(reason)
            nodes = frame(device)
            if game == 'duel':
                shared.append({t for t in nodes if '方生命 ' in t or '受伤 ' in t})
            else:
                shared.append({i: t for i, (t, _) in tiles(nodes, 7).items()})
            device.screenshot(f'{game}-{device.name}-result.png')
            check_logs(device)
            device.click_scrolled('回游戏列表')
        if not shared[0] or shared[0] != shared[1]:
            raise DriverError('双端结算不一致')
        print(f'通过：{title} 好友开局、重连和自然结算', flush=True)
        a.click_scrolled(title)
        a.click_scrolled('创建邀请码房间')
        code = a.share_code('分享邀请码')
        if not code.startswith(f'QJ-G2.{game}.'):
            raise DriverError('房间标识不正确')
        b.click_scrolled('输入游戏邀请码')
        b.enter_code(code)
        b.click('加入对局')
        for device in (a, b):
            device.wait_text('第 0 手' if game == 'pasture' else '第 1 回合')
        b.resign()
        a.wait_text('你赢了')
        b.wait_text('对手赢了')
        for device in (a, b):
            device.click_scrolled('回游戏列表')
        print(f'通过：{title} 邀请码和认输', flush=True)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main(solo, online, 'originals', __doc__)
