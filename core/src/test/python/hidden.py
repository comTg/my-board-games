"""Android acceptance of hidden games, using only the visible labels on disposable devices."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
from classics import (APP, DriverError, OUTCOMES, invite_from_game, main, poll, reconnect, tap, text, turn_order)

GAMES = {'planes': ('炸飞机', '轰炸', 10), 'banqi': ('翻翻棋', '行动', 4), 'mines': ('双人扫雷', '探查', 8)}


def check_logs(device):
    pid = device.adb('shell', 'pidof', APP).decode('ascii').strip()
    if not pid.isdecimal():
        raise DriverError('找不到对局进程')
    logs = device.adb('logcat', '-d', '--pid=' + pid)
    if re.search(rb'"(?:moves|target|feedback|fleet|seed|deck|resigned)"\s*:|AirfieldView\(|BoardTable\(', logs):
        raise DriverError('应用日志中出现棋局数据')


def frame(device):
    return {text(n): n for n in device.nodes() if text(n)}


def step(nodes):
    return next((int(m[1]) for t in nodes if (m := re.search(r'第 (\d+) 手$', t))), -1)


def tiles(nodes, width):
    return {(int(m[2]) - 1) * width + ord(m[1]) - 65: (m[3], node) for t, node in nodes.items()
            if (m := re.match(r'([A-J])(\d+)，([^，]+)', t))}


def action(game, devices, minimum=0):
    def ready():
        for device in devices:
            nodes = frame(device)
            if nodes.keys() & OUTCOMES or ('轮到你' + GAMES[game][1] in nodes and step(nodes) >= minimum):
                return device, nodes
    return poll(f'{game} 第 {minimum} 手以后行动或结算', ready, 45)


def place(device, fixed):
    device.wait_text('布置你的飞机')
    if fixed:
        for index in (2, 17, 63):
            device.tap(tiles(frame(device), 10)[index][1])
            device.click_scrolled('放置')
    else:
        device.click_scrolled('随机')
    device.screenshot('planes-deploy.png')
    if device.click_scrolled('锁定布阵'):
        device.scroll_to_top()


def distance(a, b, w=4):
    return abs(a // w - b // w) + abs(a % w - b % w)


def banqi(board, color, online):
    """Play from face-up pieces. In a friend game make a legal repetition when both have space."""
    enemy = '黑' if color == '红' else '红'
    def moves(side):
        return [(i, j) for i, p in board.items() if p.startswith(side)
                for j, q in board.items() if q == '空格' and distance(i, j) == 1]
    walk = moves(color)
    if online:
        for i, j in walk:
            for k, l in moves(enemy):
                if j != l:
                    return [(i, j), (k, l), (j, i), (l, k)] * 2
    ranks = {s: i for i, group in enumerate(('兵卒', '炮', '马', '车', '相象', '士仕', '帅将')) for s in group}
    victims = [j for j, p in board.items() if p.startswith(enemy)]
    eats = []
    for i, p in board.items():
        if not p.startswith(color):
            continue
        for j in victims:
            a, b = ranks[p[1]], ranks[board[j][1]]
            if a == 1:
                if i // 4 != j // 4 and i % 4 != j % 4:
                    continue
                stride = 1 if i // 4 == j // 4 else 4
                if sum(board[c] != '空格' for c in range(min(i, j) + stride, max(i, j), stride)) != 1:
                    continue
            elif distance(i, j) != 1 or (a, b) == (6, 0) or (a < b and (a, b) != (0, 6)):
                continue
            eats.append((b, i, j))
    if eats:
        return [max(eats)[1:]]
    for i, p in board.items():
        if p == '暗子':
            return [(None, i)]
    # Close the distance to the nearest opponent, or let a repeated position settle.
    return [min(walk, key=lambda move: min(distance(move[1], j) for j in victims))]


def bomb(board):
    """Use the public hit pattern, never the device's private storage."""
    scores = {i: 0 for i, t in board.items() if t == '未轰炸'}
    for i in scores:
        for dx, dy in ((0, 1), (0, -1), (1, 0), (-1, 0)):
            body = [(i % 10 + dx * r + dy * c, i // 10 + dy * r - dx * c)
                    for r, w in ((1, 2), (2, 0), (3, 1)) for c in range(-w, w + 1)]
            if all(0 <= x < 10 and 0 <= y < 10 and board[x + y * 10] in ('未轰炸', '机身') for x, y in body):
                scores[i] += 5 ** sum(board[x + y * 10] == '机身' for x, y in body)
    return max(scores, key=scores.get)


def probe(board):
    possible = {i: .15 for i, t in board.items() if t == '未探查'}
    safe = set()
    for i, t in board.items():
        if not t.startswith('周围'):
            continue
        near = [j for j in board if max(abs(j // 8 - i // 8), abs(j % 8 - i % 8)) == 1]
        cells = [j for j in near if j in possible]
        left = int(t.split()[1]) - sum(board[j].endswith('地雷') for j in near)
        if left == 0:
            safe.update(cells)
        for j in cells:
            possible[j] = max(possible[j], left / len(cells))
    return max(possible, key=lambda j: -1 if j in safe else possible[j])


def finish(game, devices, first, nodes, online):
    device = first
    plan = []
    while not nodes.keys() & OUTCOMES:
        n = step(nodes)
        if n < 0 or n > 300:
            raise DriverError('手数异常或未在预算内自然结算')
        if online and n == 2:
            reconnect(*devices, n)
            restored = frame(device)
            if tiles(nodes, GAMES[game][2]).keys() != tiles(restored, GAMES[game][2]).keys():
                raise DriverError('重连后棋格不一致')
            if sorted(t for t in nodes if '，' in t) != sorted(t for t in restored if '，' in t):
                raise DriverError('重连改变了已知信息')
            nodes = restored
        grid = tiles(nodes, GAMES[game][2])
        board = {i: t for i, (t, _) in grid.items()}
        src = None
        if game == 'planes':
            if online:
                dest = (2, 0, 17, 1, 63)[n]
            else:
                dest = bomb(board)
        elif game == 'banqi':
            if not plan:
                color = '红' if '你 · 红方' in nodes else '黑'
                plan = banqi(board, color, online)
            src, dest = plan.pop(0)
        else:
            dest = probe(board)
        target = grid[dest][1]
        if src is not None:
            tap(device, grid[src][1], target, target)
        elif n == 0:
            device.screenshot(f'{game}-opening.png')
            device.tap(target)
            if device.click_scrolled('确认' + ('翻开' if game == 'banqi' else GAMES[game][1])):
                device.scroll_to_top()
        else:
            tap(device, target, target)
        if online and game != 'mines':
            candidates = [devices[1] if devices[0] is device else devices[0]]
        else:
            candidates = devices
        device, nodes = action(game, candidates, n + 1)
        if n % 10 == 0:
            print(f'{game} 已确认 {step(nodes)} 手', flush=True)
    return step(nodes)


def solo(a):
    a.wait_offline()
    for game, (title, verb, width) in GAMES.items():
        for level in ('简单', '普通', '困难'):
            a.click_scrolled(title)
            a.wait_text(title + '棋桌')
            a.click_scrolled('人机对战')
            a.click(level)
            a.click_scrolled('开始对局')
            if game == 'planes':
                place(a, False)
            _, nodes = action(game, [a])
            if '人机 · ' + level not in nodes or step(nodes) != 0:
                raise DriverError('开局难度或手数不符')
            if level == '简单':
                finish(game, [a], a, nodes, False)
                a.screenshot(f'{game}-solo-result.png')
                if a.click_scrolled('再来一局'):
                    a.scroll_to_top()
                a.wait_text('第 0 手')
            else:
                while True:
                    grid = tiles(nodes, width)
                    target = next(node for t, node in grid.values() if t in ('未轰炸', '暗子', '未探查'))
                    tap(a, target, target)
                    _, after = action(game, [a], step(nodes) + 1)
                    if step(after) > step(nodes) + 1 or after.keys() & OUTCOMES:
                        break
                    nodes = after  # Found a mine; it is still our turn.
                a.screenshot(f'{game}-{level}.png')
            if not frame(a).keys() & OUTCOMES:
                a.resign()
                a.wait_text('AI 赢了')
            check_logs(a)
            a.click_scrolled('回游戏列表')
            print(f'通过：{title} · {level} 离线开局和结算', flush=True)
    a.wait_offline()


def online(a, b, friend):
    for game, (title, verb, _) in GAMES.items():
        a.click_scrolled(title)
        a.wait_text(title + '棋桌')
        invite_from_game(a, friend)
        b.click('接受邀请')
        if game == 'planes':
            with ThreadPoolExecutor(2) as pool:
                list(pool.map(place, (a, b), (True, True)))
        first, second = turn_order(a, b, '轮到你' + verb)
        n = finish(game, [a, b], first, frame(first), True)
        results = []
        shared = []
        for device in (first, second):
            device.wait_text(f'对局结束 · 第 {n} 手')
            nodes = frame(device)
            results.append(next(iter(nodes.keys() & OUTCOMES)))
            if game == 'planes':  # Each player has a different radar.
                shared.append(next(t for t in nodes if t.startswith('击毁三架飞机，')))
            else:
                shared.append({i: t for i, (t, _) in tiles(nodes, GAMES[game][2]).items()})
            check_logs(device)
            device.screenshot(f'{game}-{device.name}-result.png')
            device.click_scrolled('回游戏列表')
        if results not in (['你赢了', '对手赢了'], ['对手赢了', '你赢了'], ['这局和了'] * 2):
            raise DriverError('双端胜负不一致')
        if not shared[0] or shared[0] != shared[1]:
            raise DriverError('双端公开终局不一致')
        print(f'通过：{title} 好友局第 {n} 手自然结束，先手视角「{results[0]}」', flush=True)
        room(a, b, game)


def room(a, b, game):
    title = GAMES[game][0]
    a.click_scrolled(title)
    a.click_scrolled('创建邀请码房间')
    code = a.share_code('分享邀请码')
    if not code.startswith(f'QJ-G2.{game}.'):
        raise DriverError('房间标识有误')
    b.click_scrolled('输入游戏邀请码')
    b.enter_code(code)
    b.click('加入对局')
    for device in (a, b):
        device.wait_text('第 0 手')
    b.resign()
    a.wait_text('你赢了')
    b.wait_text('对手赢了')
    for device in (a, b):
        device.click_scrolled('回游戏列表')
    print(f'通过：{title} 邀请码开局与认输', flush=True)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main(solo, online, 'hidden', __doc__)
