"""Exercise real foreground changes, lost processes and late results on two disposable AVDs."""
from pathlib import Path
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
from classics import APP, DriverError, invite_from_game, main, poll
from originals import locked_resume, lock, ready


def invite(a, b, friend, title, first):
    a.click_scrolled(title)
    a.wait_text(title + '棋桌')
    invite_from_game(a, friend)
    b.click('接受邀请')
    for device in (a, b):
        device.wait_text(first)


def home(device):
    device.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')


def start_local(device, title):
    device.click_scrolled(title)
    device.click_scrolled('人机对战')
    device.click_scrolled('开始对局')
    device.wait_text(title)


def late_finish(a, b, friend):
    invite(a, b, friend, '冰湖对决', '第 1 回合')
    nodes = ready(b, 'ice', 1)
    lock(b, 'ice', nodes, 31 if '你 · 红方' in nodes else 17)
    locked_resume(a, b, 'ice')
    # Suspend the guest just before confirmation, not after receipt of the winning snapshot.
    a.click_scrolled('认输')
    button = a.wait_text('确认认输')
    home(b)
    a.tap(button)
    a.wait_text('对手赢了')
    a.click_scrolled('回游戏列表')
    start_local(a, '指令足球')
    b.start()
    b.wait_text('你赢了', 50)
    b.wait_text('好友已认输。')
    b.screenshot('late-win.png')
    a.resign()
    a.wait_text('AI 赢了')
    for device in (a, b):
        device.click_scrolled('回游戏列表')
    print('通过：锁定后恢复，房主切到离线足球后客机仍补到终局', flush=True)


def abandon(a, b, friend):
    invite(a, b, friend, '播棋', '第 0 手')
    home(b)
    a.wait_text('正在重新连接', 35)
    a.wait_text('放弃本局', 45)
    a.click('放弃本局')
    a.click('继续等待')
    a.click('重新连接')
    a.click('放弃本局')
    a.wait_text('确认放弃')
    a.screenshot('abandon.png')
    a.click('确认放弃')
    a.wait_text('已放弃本局，不计胜负。')
    b.start()
    b.wait_text('对方已丢失本局状态，无法恢复，请重新开局。', 50)
    for device in (a, b):
        device.wait_text('游戏大厅')
    print('通过：超时后可继续等待、重试和确认放弃，双方均能退出', flush=True)


def process_loss(a, b, friend):
    invite(a, b, friend, '草地争夺战', '第 0 手')
    if not a.owns_serial():
        raise DriverError('禁止操作非临时设备')
    a.adb('shell', 'am', 'force-stop', APP)
    a.start()
    a.wait_text('游戏大厅', 45)
    b.wait_text('对方已丢失本局状态，无法恢复，请重新开局。', 60)
    b.screenshot('peer-gone.png')
    start_local(b, '双人扫雷')
    b.wait_text('轮到你探查')
    b.resign()
    b.wait_text('AI 赢了')
    b.click_scrolled('回游戏列表')
    print('通过：对方进程重启，草地棋桌自动释放并能开人机', flush=True)


def football_resume(a, b, friend):
    invite(a, b, friend, '指令足球', '第 1 / 24 回合')
    home(b)
    a.wait_text('重连中', 40)
    b.start()
    for device in (a, b):
        device.wait_text('轮到你出招', 50)
    b.resign()
    a.wait_text('你赢了')
    b.wait_text('对手赢了')
    for device in (a, b):
        device.click_scrolled('回游戏列表')
    print('通过：指令足球短暂断线、恢复与认输结算', flush=True)


def rotate_form(device, entry, heading):
    if not device.owns_serial():
        raise DriverError('禁止操作非临时设备')
    # Use a dummy string: this must never send a real invitation.
    device.click_scrolled(entry)
    device.enter_text('test-draft')
    def has_text():
        return any(n.get('class') == 'android.widget.EditText' and n.get('text') == 'test-draft' for n in device.nodes())
    poll('输入测试文本', has_text)
    try:
        for mode in ('1', '0'):
            device.adb('shell', 'wm', 'user-rotation', 'lock', mode)
            poll('屏幕完成旋转', lambda: ('mCurrentRotation=ROTATION_' + ('90' if mode == '1' else '0')) in
                 device.adb('shell', 'dumpsys', 'window', 'displays').decode(errors='replace'))
            poll('旋转后保留邀请码', has_text)
    finally:
        device.adb('shell', 'wm', 'user-rotation', 'free')
    device.click('返回')
    device.wait_text(heading)
    device.click_scrolled(entry)
    poll('重新打开输入框', lambda: any(n.get('class') == 'android.widget.EditText' for n in device.nodes()))
    if has_text():
        raise DriverError('重新进入房间表单仍带有上一次的草稿')
    device.click('返回')
    print(f'通过：{entry}旋转保留，离开后清空', flush=True)


def rotation(device):
    rotate_form(device, '输入游戏邀请码', '游戏')
    device.click('好友')
    rotate_form(device, '添加好友', '好友')
    device.click('游戏')


def online(a, b, friend):
    late_finish(a, b, friend)
    abandon(a, b, friend)
    football_resume(a, b, friend)
    process_loss(a, b, friend)
    rotation(a)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main(rotation, online, 'recovery', __doc__)
