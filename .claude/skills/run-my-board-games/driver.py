"""Build and exercise the Android UI on disposable emulators (Python stdlib only)."""

import argparse
from contextlib import ExitStack
import json
import os
from pathlib import Path
import re
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time
import uuid
import xml.etree.ElementTree as ET
import zlib

ROOT = Path(__file__).resolve().parents[3]
APP = "org.boardgames.prototype"
ACTIVITY = APP + "/.MainActivity"
APK = ROOT / "app/build/run-skill/outputs/apk/debug/app-debug.apk"
IMAGE = "system-images;android-36;default;x86_64"
CODE = re.compile(
    r"MBG[12]\.[A-Za-z0-9_-]+|QJ-(?:[PG]1|G2\.(?:reversi|tic-tac-toe|connect-four|xiangqi|"
    r"football|instruction-football|quoridor|jungle|boxes|kalah|planes|banqi|mines|ice|duel|pasture))\.[0-9a-f]{64}\.[0-9a-f]{32}"
)
BOARDS = {
    # Description prefix, columns, rows, intersection-based taps.
    "gomoku": ("十五乘十五", 15, 15, True),
    "reversi": ("八乘八", 8, 8, False),
    "tic-tac-toe": ("三乘三", 3, 3, False),
    "connect-four": ("七乘六", 7, 6, False),
    "xiangqi": ("九乘十", 9, 10, True),
}
NEW_GAMES = {"connect-four": "四子棋", "xiangqi": "中国象棋"}


class DriverError(Exception):
    pass


def render(data):
    return CODE.sub("[邀请码已省略]", data.decode("utf-8", errors="replace"))


def run(argv, *, env, cwd=ROOT, input_data=None, timeout=30):
    # Use Windows batch launchers directly; no untrusted UI values go to a batch script.
    try:
        proc = subprocess.run(
            [str(arg) for arg in argv], cwd=cwd, env=env, input=input_data,
            capture_output=True, timeout=timeout,
        )
    except subprocess.TimeoutExpired:
        raise DriverError(f"{Path(argv[0]).name} 超时（{timeout} 秒）") from None
    except OSError as error:
        raise DriverError(f"无法启动 {Path(argv[0]).name}：{error.strerror}") from None
    if proc.returncode:
        raise DriverError(f"{Path(argv[0]).name} 退出码 {proc.returncode}\n{render(proc.stdout + proc.stderr)[-5000:]}")
    return proc.stdout


def poll(label, probe, seconds=30):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        result = probe()
        if result is not None and result is not False:
            return result
        time.sleep(0.5)
    raise DriverError(f"等待超时：{label}")


class Sdk:
    def __init__(self, port_start=5554):
        self.port_start = port_start
        env = os.environ.copy()
        default = Path(env.get("LOCALAPPDATA", str(Path.home()))) / "Android/Sdk"
        self.root = Path(env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT") or default)
        env["ANDROID_HOME"] = str(self.root)
        env["ANDROID_SDK_ROOT"] = str(self.root)
        self.env = env
        self.adb = self.tool("platform-tools/adb", ".exe")
        self.emulator = self.tool("emulator/emulator", ".exe")
        self.avdmanager = self.tool("cmdline-tools/latest/bin/avdmanager", ".bat")
        if not (self.root / IMAGE.replace(";", "/") / "package.xml").is_file():
            raise DriverError(f"Android SDK 缺少模拟器镜像 {IMAGE}")

    def tool(self, path, suffix):
        target = self.root / (path + (suffix if os.name == "nt" else ""))
        if not target.is_file():
            raise DriverError(f"Android SDK 缺少 {target}")
        return target

    def command(self, *argv, **kwargs):
        return run(argv, env=self.env, **kwargs)

    def build(self):
        wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
        print("构建 x86_64 调试 APK…", flush=True)
        self.command(wrapper, "--project-cache-dir", ROOT / ".gradle/run-skill",
                     "-I", Path(__file__).with_name("smoke.gradle"),
                     "-PandroidAbis=x86_64", ":app:assembleDebug", timeout=1200)
        if not APK.is_file():
            raise DriverError("Gradle 未生成调试 APK")

    def free_port(self):
        devices = self.command(self.adb, "devices").decode("utf-8", errors="replace")
        for port in range(self.port_start, 5681, 2):
            if f"emulator-{port}\t" in devices:
                continue
            try:
                with socket.socket() as console, socket.socket() as transport:
                    console.bind(("127.0.0.1", port))
                    transport.bind(("127.0.0.1", port + 1))
                return port
            except OSError:
                pass
        raise DriverError("没有空闲的模拟器控制台端口")


class Device:
    def __init__(self, sdk, name, out):
        self.sdk = sdk
        self.name = name
        self.out = out
        self.avd = "mbg-" + name + "-" + uuid.uuid4().hex[:8]
        self.serial = None
        self.process = None
        self.strip = None

    def adb(self, *args, timeout=25):
        return self.sdk.command(self.sdk.adb, "-s", self.serial, *args, timeout=timeout)

    def launch(self, stack, apk, *, offline=False, camera_image=None):
        scratch = stack.enter_context(tempfile.TemporaryDirectory(prefix="mbg-avd-", ignore_cleanup_errors=True))
        env = dict(self.sdk.env, ANDROID_AVD_HOME=scratch)
        run((self.sdk.avdmanager, "create", "avd", "--name", self.avd, "--package", IMAGE,
             "--device", "pixel_6"), env=env, input_data=b"no\n", timeout=90)
        port = self.sdk.free_port()
        self.serial = f"emulator-{port}"
        logfile = stack.enter_context((self.out / f"emulator-{self.name}.log").open("wb"))
        camera = ["-camera-back", f"imagefile:{camera_image}"] if camera_image is not None else []
        self.process = subprocess.Popen(
            [str(self.sdk.emulator), "-avd", self.avd, "-port", str(port), "-no-window", "-no-audio",
             "-no-snapshot", "-no-boot-anim", "-gpu", "swiftshader", *camera],
            env=env, stdin=subprocess.DEVNULL, stdout=logfile, stderr=subprocess.STDOUT,
        )
        stack.callback(self.stop)
        print(f"等待测试模拟器 {self.name} 启动…", flush=True)

        def booted():
            if self.process.poll() not in (None, 0):
                raise DriverError(f"模拟器启动失败；见 emulator-{self.name}.log")
            try:
                return self.adb("shell", "getprop", "sys.boot_completed", timeout=4).strip() == b"1"
            except DriverError:
                return False

        poll(f"模拟器 {self.name} sys.boot_completed", booted, 240)
        if not self.owns_serial():
            raise DriverError(f"{self.serial} 不是脚本创建的测试 AVD")
        self.adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        self.adb("shell", "wm", "dismiss-keyguard")
        if offline:
            # Only after verifying ownership, and before installing or launching the app.
            self.adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
            self.adb("shell", "svc", "wifi", "disable")
            self.adb("shell", "svc", "data", "disable")
        self.adb("install", "-r", apk, timeout=150)
        if offline:
            self.wait_offline()
        self.start()
        try:
            self.wait_text("进入棋桌", 90)
        except DriverError:
            try:
                self.screenshot(f"startup-{self.name}.png")
            except DriverError:
                pass  # Preserve the startup error if the app is not visible.
            raise

    def wait_offline(self):
        def offline():
            airplane = self.adb("shell", "settings", "get", "global", "airplane_mode_on")
            connectivity = self.adb("shell", "dumpsys", "connectivity")
            return airplane.strip() == b"1" and any(
                line.strip() == b"Active default network: none" for line in connectivity.splitlines()
            )

        poll(f"{self.name} 飞行模式已开启且没有活动的默认网络", offline)

    def owns_serial(self):
        reply = self.adb("emu", "avd", "name", timeout=8).splitlines()
        return bool(reply and reply[0] == self.avd.encode("ascii"))

    def stop(self):
        try:
            if self.owns_serial():
                self.adb("emu", "kill", timeout=8)
        except DriverError:
            pass
        try:
            self.process.wait(timeout=15)
        except subprocess.TimeoutExpired:
            self.process.terminate()
            try:
                self.process.wait(timeout=8)
            except subprocess.TimeoutExpired:
                self.process.kill()
                self.process.wait()

    def start(self):
        result = self.adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
                          "-c", "android.intent.category.LAUNCHER", "-n", ACTIVITY)
        if b"Status: ok" not in result:
            if b"Status: timeout" in result:
                # A cold emulator may draw its first frame after am start's own deadline.
                try:
                    self.wait_text("进入棋桌", 45)
                    return
                except DriverError:
                    pass
            crash = self.adb("logcat", "-d", "-b", "crash")
            (self.out / f"app-{self.name}-crash.log").write_text(render(crash), encoding="utf-8")
            raise DriverError(f"无法启动测试应用：{render(result)}")

    def tree(self):
        for target in ("/dev/tty", "/proc/self/fd/1"):
            try:
                xml = self.adb("exec-out", "uiautomator", "dump", target, timeout=12)
                start, end = xml.find(b"<hierarchy"), xml.rfind(b"</hierarchy>")
                if start >= 0 and end >= 0:
                    return list(ET.fromstring(xml[start:end + len(b"</hierarchy>")]).iter("node"))
            except (DriverError, ET.ParseError):
                continue
        return []

    def nodes(self):
        return [node for node in self.tree() if node.get("package") == APP]

    def wait_text(self, label, seconds=30):
        return poll(f"{self.name} 显示「{label}」", lambda: self.find(label), seconds)

    def find(self, label):
        return next((n for n in self.nodes() if text(n) == label), None)

    def tap(self, node):
        x0, y0, x1, y1 = bounds(node)
        self.adb("shell", "input", "tap", str((x0 + x1) // 2), str((y0 + y1) // 2))

    def click(self, label):
        def enabled():
            return next((node for node in self.nodes() if text(node) == label and node.get("enabled") == "true"), None)

        self.tap(poll(f"{self.name} 的「{label}」可操作", enabled))

    def swipe(self, *, down):
        areas = [bounds(node) for node in self.nodes() if node.get("scrollable") == "true"]
        if not areas:
            return False
        x0, y0, x1, y1 = max(areas, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))
        # Use the right gutter to avoid pressing on the board, chips, or cards.
        x = round(x1 - 0.02 * (x1 - x0))
        top = round(y0 + 0.20 * (y1 - y0))
        bottom = round(y0 + 0.82 * (y1 - y0))
        start, end = (bottom, top) if down else (top, bottom)
        self.adb("shell", "input", "swipe", str(x), str(start), str(x), str(end), "320")
        return True

    def click_scrolled(self, label):
        if self.find(label) is None:
            # Compose keeps the scroll position when returning to a page.
            for down in (True, False):
                for _ in range(3):
                    if not self.swipe(down=down):
                        break
                    if self.find(label) is not None:
                        self.click(label)
                        return True
        self.click(label)
        return False

    def scroll_to_top(self):
        for _ in range(2):
            if not self.swipe(down=False):
                break

    def wait_selected(self, label):
        def selected():
            nodes = self.nodes()
            parents = {child: parent for parent in nodes for child in parent}
            for node in nodes:
                if text(node) == label:
                    # Compose may expose the chip's state separately from its text.
                    while node is not None:
                        if node.get("selected") == "true" or node.get("checked") == "true":
                            return node
                        node = parents.get(node)
            return None

        poll(f"{self.name} 已选中「{label}」", selected)

    def board(self, moves, game="gomoku", *, last_move=None):
        prefix, _, _, _ = BOARDS[game]
        expected = f"{prefix}棋盘，共 {moves} 手"
        if last_move is not None:
            expected += f"，最近一手 {last_move}"
        return poll(f"{self.name} 显示「{expected}」", lambda: next((node for node in self.nodes()
                    if text(node).startswith(expected)), None), 30)

    def tap_cells(self, cells, moves, game="gomoku"):
        x0, y0, x1, y1 = bounds(self.board(moves, game))
        _, columns, rows, intersections = BOARDS[game]

        def point(a, b, index, size):
            fraction = index / (size - 1) if intersections else (index + 0.5) / size
            return round(a + (b - a) * (0.09 + (0.952 - 0.09) * fraction))

        # Scale each axis separately, including for the two rectangular boards.
        # Send multiple taps together when testing quick changes of selection.
        command = "; ".join(
            f"input tap {point(x0, x1, column, columns)} {point(y0, y1, row, rows)}" for column, row in cells
        )
        self.adb("shell", command)

    def tap_cell(self, column, row, moves, game="gomoku"):
        self.tap_cells(((column, row),), moves, game)

    def play(self, column, row, moves, game="gomoku"):
        self.tap_cell(column, row, moves, game)
        self.click(f"确认 {coordinate((column, row))}")

    def confirm_move(self, move):
        if self.click_scrolled(f"确认 {move}"):
            self.scroll_to_top()

    def drop(self, column, row, moves):
        self.tap_cell(column, 0, moves, "connect-four")
        self.confirm_move(coordinate((column, row)))

    def move_piece(self, source, destination, moves):
        self.tap_cell(*source, moves, "xiangqi")
        self.tap_cell(*destination, moves, "xiangqi")
        self.confirm_move(f"{coordinate(source)} → {coordinate(destination)}")

    def resign(self):
        scrolled = self.click_scrolled("认输")
        self.click("确认认输")
        if scrolled:
            self.scroll_to_top()

    def enter_code(self, code):
        if not CODE.fullmatch(code):
            raise DriverError("拒绝将未知格式的邀请码传给 ADB input")
        self.enter_text(code)

    def enter_text(self, value):
        if not re.fullmatch(r"[A-Za-z0-9_.:/\[\]-]+", value):
            raise DriverError("拒绝将未知格式的文本传给 ADB input")
        editor = poll(f"{self.name} 出现输入框", lambda: next(
            (n for n in self.nodes() if n.get("class") == "android.widget.EditText"), False,
        ))
        self.tap(editor)
        self.adb("shell", f"input text '{value}'", timeout=35)
        ime = self.adb("shell", "dumpsys", "input_method")
        if b"mInputShown=true" in ime or b"mShowRequested=true" in ime:
            self.adb("shell", "input", "keyevent", "KEYCODE_BACK")

    def relay_only(self):
        label = self.wait_text("仅经中继（关闭本机 UDP 直连）")
        left, y0, _, y1 = bounds(label)
        switch = next((n for n in self.nodes() if n.get("checkable") == "true"
                       and bounds(n)[2] <= left and bounds(n)[1] < y1 and bounds(n)[3] > y0), None)
        if switch is None:
            raise DriverError(f"找不到 {self.name} 的仅中继开关")
        self.tap(switch)
        if not any(n.get("checked") == "true" and n.get("bounds") == switch.get("bounds") for n in self.nodes()):
            raise DriverError(f"{self.name} 的仅中继模式未开启")

    def share_code(self, label="分享邀请"):
        self.click_scrolled(label)

        def preview():
            for n in self.tree():
                candidate = text(n)
                if CODE.fullmatch(candidate) and len(candidate) > 80:
                    return candidate
            return None

        code = poll("系统分享面板显示完整邀请码", preview, 25)
        # Do not choose a share target or touch the clipboard.
        self.adb("shell", "input", "keyevent", "KEYCODE_BACK")
        return code

    def raw_screen(self):
        raw = self.adb("exec-out", "screencap")
        width, height, format_id = struct.unpack_from("<III", raw)
        header_size = len(raw) - width * height * 4
        if format_id != 1 or header_size not in (12, 16):
            raise DriverError("截图不是预期的 RGBA 格式或不完整")
        return width, height, header_size, raw

    def color_share(self, color, name=None):
        """Drawn reactions carry no text while they move, so look for their own colour on the raw screen."""
        width, height, header_size, raw = self.raw_screen()
        share = raw.count(bytes.fromhex(color) + b"\xff") / (width * height)
        if name is not None:
            self.save_raw(width, height, header_size, raw, name)
        return share

    def save_raw(self, width, height, header_size, raw, name):
        stride = width * 4
        rows = b"".join(b"\x00" + raw[at:at + stride] for at in range(header_size, len(raw), stride))
        (self.out / name).write_bytes(png(width, height, rows))

    def band_share(self, color):
        """The same for a strip across the middle of the board, cut out on the device: a full frame takes too long to
        fetch for something that is only there for two seconds."""
        if self.strip is None:
            width, height, header_size, _ = self.raw_screen()
            self.strip = (header_size + width * 4 * round(height * 0.42) + 1, width * 4 * 48)
        start, size = self.strip
        band = self.adb("exec-out", f"screencap | tail -c +{start} | head -c {size}")
        return band.count(bytes.fromhex(color) + b"\xff") * 4 / size

    def pair_camera_image(self, destination):
        # Feed the camera the QR exactly as drawn on another device, without decoding it here.
        x0, y0, x1, y1 = bounds(self.wait_text("好友配对二维码"))
        width, height, header_size, raw = self.raw_screen()
        if not (0 <= x0 < x1 <= width and 0 <= y0 < y1 <= height):
            raise DriverError("配对二维码不在截图范围内")
        # The Pixel 6 imagefile camera's portrait preview shifts a square source right.
        # Pad asymmetrically so the captured code lands inside the scanner's central frame.
        padding = (x1 - x0) // 2
        left = padding // 7
        image_width, image_height = x1 - x0 + 2 * padding, y1 - y0 + 2 * padding
        left_margin, right_margin = b"\xff" * (4 * left), b"\xff" * (4 * (2 * padding - left))
        blank = (b"\x00" + b"\xff" * (4 * image_width)) * padding
        rows = b"".join(b"\x00" + left_margin + raw[header_size + 4 * (y * width + x0):header_size + 4 * (y * width + x1)] + right_margin
                        for y in range(y0, y1))

        destination.write_bytes(png(image_width, image_height, blank + rows + blank))

    def scan_pair_qr(self):
        self.click("扫一扫")

        def scanned():
            nodes = self.tree()
            labels = {text(n) for n in nodes}
            if "确认是好友" in labels:
                return True
            for label in labels:
                if label in ("无法扫码", "配对码无效，请核对后重试。") or label.startswith(("配对码已失效", "连不上好友设备", "好友正在处理")):
                    raise DriverError(f"{self.name} 扫码配对失败：{label}")
            permission = next((n for n in nodes if n.get("resource-id", "").endswith(":id/permission_allow_foreground_only_button")), None)
            if permission is not None:
                self.tap(permission)
            return False

        poll(f"{self.name} 扫到二维码并进入确认页", scanned, 45)

    def screenshot(self, name):
        # Only capture the controlled emulator; no personal device or ingress token is in shot.
        if not self.nodes():
            raise DriverError("不在测试应用界面，拒绝截图")
        png = self.adb("exec-out", "screencap", "-p")
        if not png.startswith(b"\x89PNG\r\n\x1a\n"):
            raise DriverError("截图不是有效的 PNG")
        (self.out / name).write_bytes(png)


def png(width, height, rows):
    """An RGBA image from rows that already start with their filter byte."""
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 1)) + chunk(b"IEND", b""))


def text(node):
    return node.get("text") or node.get("content-desc") or ""


def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))


def coordinate(cell):
    column, row = cell
    return f"{chr(65 + column)}{row + 1}"


def smoke(a):
    a.screenshot("games.png")
    a.click("进入棋桌")
    a.wait_text("查看规则")
    a.screenshot("game-detail.png")
    a.adb("shell", "input", "keyevent", "KEYCODE_BACK")
    a.click("好友")
    a.wait_text("还没有配对好友")
    a.screenshot("friends.png")
    a.click("添加好友")
    a.wait_text("扫一扫")
    a.wait_text("显示二维码")
    a.wait_text("对方的配对码")
    a.screenshot("add-friend.png")
    a.click("返回")
    a.click("邀请")
    a.wait_text("暂时没有邀请")
    a.screenshot("invites.png")
    a.click("游戏")
    a.click_scrolled("中继设置")
    a.wait_text("未配置 · 不影响离线人机")
    a.enter_text("relay.example.org")
    a.click("保存中继地址")
    a.wait_text("请输入 HTTPS 中继根地址，不含路径、账号或参数。")
    a.screenshot("smoke.png")
    a.click("返回")
    a.click_scrolled("联机诊断")
    a.wait_text("请返回游戏页，在「中继设置」中配置地址。")
    print("通过：Android 游戏首页、详情、好友和邀请空状态；默认无中继，非 HTTPS 地址被拒绝。")


def release(a, core):
    """A shell as it is published, with its own game core or with a signed one stored the way a phone would store it."""
    def pid():
        return a.adb("shell", f"pidof {APP} || true").strip()

    expected = "built in"
    if core is not None:
        manifest = next(core.glob("qijian-core-*.json"))
        version = json.loads(json.loads(manifest.read_text(encoding="utf-8"))["release"])
        code, expected = version["versionCode"], "downloaded"
        a.adb("root")
        poll("模拟器的 root 权限", lambda: root(a), 30)
        cores = f"/data/data/{APP}/files/cores"
        folder = f"{cores}/{code}"
        a.adb("shell", "am", "force-stop", APP)
        a.adb("shell", "mkdir", "-p", folder)
        a.adb("push", core / f"qijian-core-{code}.jar", f"{folder}/core.jar")
        a.adb("push", manifest, f"{folder}/release.json")
        owner = a.adb("shell", "stat", "-c", "%u:%g", f"/data/data/{APP}").decode("ascii").strip()
        a.adb("shell", "chown", "-R", owner, cores)
        a.adb("shell", "chmod", "444", f"{folder}/core.jar")  # Android 14+ refuses to run writable code.
        a.adb("shell", "restorecon", "-RF", cores)
        a.adb("logcat", "-c")
        a.start()
        a.wait_text("进入棋桌", 90)
    log = a.adb("logcat", "-d", "-s", "QijianCore:*").decode("utf-8", errors="replace")
    running = re.findall(r"Game core (\S+), (built in|downloaded)", log)
    if not running or running[-1][1] != expected or (core is not None and running[-1][0] != version["versionName"]):
        raise DriverError(f"运行的不是要检查的核心包：{running}\n{log[-3000:]}")
    process, stuck = pid(), None
    try:
        smoke(a)
    except DriverError as error:
        stuck = error
    if not process or pid() != process:
        crash = render(a.adb("logcat", "-d", "-b", "crash"))[-5000:]
        raise DriverError(f"应用中途退出过\n{crash}")
    if stuck:
        raise stuck
    if core is not None:
        a.adb("shell", "input", "keyevent", "KEYCODE_HOME")
        poll("核心包通过试用", lambda: json.loads(a.adb("shell", "cat", f"{cores}/state.json"))["good"] == code, 15)
    print(f"通过：核心包 {running[-1][0]}（{'随 APK 安装' if core is None else '单独下载'}）能启动并走完界面冒烟。")


def root(device):
    try:
        return device.adb("shell", "id", "-u", timeout=5).strip() == b"0"
    except DriverError:
        return False  # adbd is restarting.


def configure_relay(device, address, *, screenshot=None):
    device.click_scrolled("中继设置")
    device.wait_text("未配置 · 不影响离线人机")
    device.enter_text(address)
    device.click("保存中继地址")
    device.wait_text("已连接中继", 45)
    if screenshot is not None:
        device.screenshot(screenshot)
    device.click("返回")


def activity_state(device):
    markers = (ACTIVITY, APP + ".MainActivity")
    dump = device.adb("shell", "dumpsys", "activity", "activities").decode("utf-8", errors="replace")
    lines = dump.splitlines()
    if any("ResumedActivity" in line and any(marker in line for marker in markers) for line in lines):
        return "resumed"
    for index, line in enumerate(lines):
        if "ActivityRecord{" in line and any(marker in line for marker in markers):
            for follow in lines[index + 1:index + 200]:
                if follow.lstrip().startswith("* "):
                    break
                if any(word in follow for word in ("state=STOPPED", "STATE_STOPPED", "mStopped=true")):
                    return "stopped"
    return "unknown"


def relay_resume(a, address):
    configure_relay(a, address, screenshot="relay-resume-first.png")
    print("通过：首次配置中继后显示「已连接中继」。", flush=True)
    a.click_scrolled("联机诊断")
    a.wait_text("好友联机测试")
    a.adb("shell", "input", "keyevent", "KEYCODE_BACK")
    a.click_scrolled("中继设置")
    a.wait_text("已连接中继", 45)
    a.screenshot("relay-resume-diagnostics.png")
    print("通过：进入联机诊断再返回后恢复「已连接中继」。", flush=True)
    pid = a.adb("shell", "pidof", APP).strip()
    if not pid:
        raise DriverError("找不到测试应用进程")
    a.adb("shell", "input", "keyevent", "KEYCODE_HOME")
    poll("按 Home 后 MainActivity 已停止", lambda: activity_state(a) == "stopped", 20)
    a.start()
    poll("重新启动后 MainActivity 已回到前台", lambda: activity_state(a) == "resumed", 20)
    if a.adb("shell", "pidof", APP).strip() != pid:
        raise DriverError("系统结束了后台测试进程，无法验证前台恢复。")
    a.wait_text("已连接中继", 45)
    a.screenshot("relay-resume-home.png")
    print("通过：首次连接、联机诊断往返、按 Home 停止后重启均恢复「已连接中继」。", flush=True)


def solo(a):
    def opening(game, difficulty):
        a.wait_text(f"人机 · {difficulty}")
        a.wait_text("轮到你落子")
        a.board(0, game)
        if a.find("互动") is not None:
            raise DriverError("人机对战没有好友，不应显示互动按钮")

    def resign():
        a.click("认输")
        a.click("确认认输")
        a.wait_text("AI 赢了")

    cases = [("gomoku", "五子棋", "简单", 7, 7)]
    for game, title, column, row in (("reversi", "黑白棋", 3, 2), ("tic-tac-toe", "井字棋", 1, 1)):
        cases.extend((game, title, difficulty, column, row) for difficulty in ("简单", "普通", "困难"))
    for game, title, difficulty, column, row in cases:
        a.click_scrolled("进入棋桌" if game == "gomoku" else title)
        a.wait_text(f"{title}棋桌")
        a.click_scrolled("人机对战")
        a.wait_text(f"{title} · 人机对战")
        if game == "gomoku":
            a.wait_selected("普通")
        a.click(difficulty)
        a.wait_selected(difficulty)
        if game == "gomoku":
            a.screenshot("solo-difficulty.png")
        a.click("开始对局")
        opening(game, difficulty)

        if game == "gomoku":
            # Rapid taps on neighboring points only change the preview.
            a.tap_cells(((7, 7), (8, 7)), 0, game)
            a.wait_text("确认 I8")
        a.tap_cell(column, row, 0, game)
        a.wait_text(f"确认 {chr(65 + column)}{row + 1}")
        a.board(0, game)
        # A deliberate pause longer than the system double-tap window must not clear the preview.
        time.sleep(1)
        a.tap_cell(column, row, 0, game)
        a.board(2, game)  # One human move followed by an automatic AI reply.
        a.wait_text("轮到你落子", 45)
        if game == "gomoku":
            # A confirmed stone cannot be played again.
            a.tap_cells(((column, row), (column, row)), 2, game)
            position = text(a.board(2, game))
            a.screenshot("solo-match.png")
            a.click("返回")
            a.wait_text("进入棋桌")
            a.click("返回当前对局")
            a.wait_text(f"人机 · {difficulty}")
            a.wait_text("轮到你落子")
            if text(a.board(2, game)) != position:
                raise DriverError("返回本地对局后，棋盘的手数或最近一手发生变化")

        if game != "gomoku" and difficulty == "困难":
            a.screenshot(f"solo-{game}-match.png")
        resign()
        if game != "gomoku" and difficulty == "困难":
            a.screenshot(f"solo-{game}-result.png")
        if game == "gomoku":
            a.screenshot("solo-result.png")
            a.click("再来一局")
            opening(game, difficulty)
            resign()
            a.click("更换难度")
            a.wait_selected(difficulty)
            a.click("困难")
            a.wait_selected("困难")
            a.wait_text("会算连续冲四，也会尝试提前拆掉你的杀法。")
            a.click("开始对局")
            opening(game, "困难")
            # Confirm by button and reach a third AI reply, which runs the tactical search.
            a.play(7, 7, 0, game)
            a.play(0, 0, 2, game)
            a.play(14, 14, 4, game)
            a.board(6, game)
            a.wait_text("轮到你落子")
            a.screenshot("solo-hard-gomoku.png")
            resign()

        a.click_scrolled("回游戏列表")
        print(f"通过：{title} · {difficulty}，预选确认、离线 AI 应手与认输结算。", flush=True)

    a.wait_offline()
    print("通过：黑白棋和井字棋三档验收；五子棋验证改选、续局、重开和换难度。测试 AVD 仍无活动的默认网络。", flush=True)


def solo_new(a):
    for game, title in NEW_GAMES.items():
        for difficulty in ("简单", "普通", "困难"):
            a.click_scrolled(title)
            a.wait_text(f"{title}棋桌")
            a.click_scrolled("人机对战")
            a.wait_text(f"{title} · 人机对战")
            a.click(difficulty)
            a.wait_selected(difficulty)
            a.click("开始对局")
            a.wait_text(f"人机 · {difficulty}")
            a.wait_text("轮到你落子")
            if game == "connect-four":
                a.drop(0, 5, 0)
            else:
                a.move_piece((1, 9), (2, 7), 0)  # B10 → C8
            a.wait_text("轮到你落子", 60)
            a.board(2, game)
            if difficulty == "困难":
                a.screenshot(f"solo-{game}-match.png")
            a.resign()
            a.wait_text("AI 赢了")
            a.board(2, game)
            if difficulty == "困难":
                a.screenshot(f"solo-{game}-result.png")
            a.click_scrolled("回游戏列表")
        print(f"通过：{title}从详情离线开局，三档均完成玩家走棋、AI 应手与认输结算。", flush=True)
    a.wait_offline()
    print("通过：验收结束时，测试 AVD 仍处于飞行模式且没有活动的默认网络。", flush=True)


def relay(a, b):
    for device in (a, b):
        device.click_scrolled("联机诊断")
    a.relay_only()
    a.click("建房并生成邀请")
    a.wait_text("等待好友加入", 30)
    code = a.share_code()
    b.click("加入房间")
    b.relay_only()
    b.enter_code(code)
    b.click("加入并发送回显")
    for device in (a, b):
        device.wait_text("回显成功", 35)
        device.wait_text("路径采样：开始：中继 · 完成：中继")
    print("通过：双方关闭 UDP 直连后，经中继回显成功。", flush=True)
    for device in (a, b):
        device.click("配对这台设备")
        device.wait_text("已配对设备")
    a.wait_text("好友在线", 35)
    b.adb("shell", "input", "keyevent", "KEYCODE_HOME")
    a.wait_text("未检测到好友在线", 35)
    a.screenshot("friend-offline.png")
    b.adb("shell", "am", "force-stop", APP)
    b.start()
    b.click_scrolled("联机诊断")
    b.wait_text("已配对设备")
    a.wait_text("好友在线", 35)
    a.click("邀请玩五子棋")
    a.wait_text("邀请已送达")
    b.wait_text("收到五子棋邀请")
    a.screenshot("invite-delivered.png")
    b.screenshot("invite-received.png")
    print("通过：配对可跨重启保留、状态从离线恢复在线、应用内邀请送达。")


def open_add_friend(device):
    if device.find("添加好友") is None:
        device.click("好友")
    device.click("添加好友")


def confirm_pair(a, b, screenshot):
    a.wait_text("确认是好友")
    label = poll("配对页显示对方设备尾号", lambda: next((
        text(node).replace("对方设备尾号", "好友", 1) for node in a.nodes()
        if text(node).startswith("对方设备尾号 · ")
    ), None))
    a.screenshot(screenshot)
    for device in (a, b):
        device.click("确认是好友")
    a.wait_text(label, 35)
    b.wait_text("已配对设备", 35)
    b.wait_text("在线", 35)
    return label


def pair(a, b, screenshot="pair-confirm.png"):
    for device in (a, b):
        open_add_friend(device)
    a.click("显示二维码")
    a.wait_text("好友配对二维码")
    code = a.share_code("分享配对码")
    b.enter_code(code)
    b.click("请求配对")
    label = confirm_pair(a, b, screenshot)
    a.wait_text("在线", 35)
    return label


def invite_from_game(device, friend):
    device.click_scrolled("邀请好友")
    # A single paired friend is invited directly. With several, select the
    # friend returned by pair() rather than relying on roster order.
    def invite_page():
        labels = {text(node) for node in device.nodes()}
        if "选择好友" in labels:
            return "choose"
        if labels & {"正在发送", "等待好友接受", "邀请未送达", "好友正在忙"}:
            return "sent"
        return None

    if poll(f"{device.name} 选择好友或发出邀请", invite_page) == "choose":
        device.click_scrolled(friend)


def friends_three(a, sdk, stack, staged_apk, address):
    def roster(expected):
        def matches():
            labels = [text(n) for n in a.nodes()]
            friends = {label for label in labels if re.fullmatch(r"好友 · [0-9a-f]{8}", label)}
            return friends == expected and labels.count("在线") == len(expected)

        poll(f"a 的 {len(expected)} 台已配对设备全部在线", matches, 45)

    def invite(peer, label, *, choose=True, screenshot):
        a.click("游戏")
        a.click_scrolled("进入棋桌")
        a.click_scrolled("邀请好友")
        if choose:
            a.wait_text("选择好友")
            a.click(label)
        peer.wait_text("收到五子棋邀请")
        peer.click("接受邀请")
        first, _ = turn_order(a, peer)
        first.tap_cell(7, 7, 0)
        first.confirm_move("H8")
        for device in (a, peer):
            device.board(1, last_move="H8")
        peer.resign()
        a.wait_text("你赢了")
        peer.wait_text("对手赢了")
        a.screenshot(screenshot)
        for device in (a, peer):
            device.click_scrolled("回游戏列表")

    open_add_friend(a)
    a.click("显示二维码")
    camera_dir = Path(stack.enter_context(tempfile.TemporaryDirectory(prefix="mbg-camera-")))
    image = camera_dir / "pair.png"
    a.pair_camera_image(image)
    b = Device(sdk, "b", a.out)
    b.launch(stack, staged_apk, camera_image=image)
    configure_relay(b, address)
    open_add_friend(b)
    scan_error = None
    try:
        b.scan_pair_qr()
    except DriverError as error:
        # Still exercise the three-device roster and matches if the virtual camera can't read.
        scan_error = error
        print(f"扫码未通过：{error}；改用文本码继续验证三设备联机。", flush=True)
        if b.find("扫描好友二维码") is not None:
            b.click("取消")
        elif b.find("无法扫码") is not None:
            b.click("知道了")
        if a.find("刷新二维码") is None:
            a.click("显示二维码")
        b.enter_code(a.share_code("分享配对码"))
        b.click("请求配对")
    friend_b = confirm_pair(a, b, "friends-scan-confirm.png" if scan_error is None else "friends-first-confirm.png")
    roster({friend_b})
    if scan_error is None:
        print("通过：B 用模拟器相机扫描 A 实际显示的二维码，双方确认完成配对。", flush=True)
    else:
        print("通过：A 与 B 用文本配对码完成配对。", flush=True)

    c = Device(sdk, "c", a.out)
    c.launch(stack, staged_apk)
    configure_relay(c, address)
    friend_c = pair(a, c, "friends-second-confirm.png")
    roster({friend_b, friend_c})
    a.screenshot("friends-two.png")
    a.adb("shell", "am", "force-stop", APP)
    a.start()
    a.wait_text("进入棋桌")
    a.click("好友")
    roster({friend_b, friend_c})
    print("通过：A 用文本配对码添加 C，重启后两位好友均保留且在线。", flush=True)

    invite(b, friend_b, screenshot="friends-b-result.png")
    invite(c, friend_c, screenshot="friends-c-result.png")
    print("通过：A 从游戏详情分别选中 B、C，各完成一盘五子棋，双方棋盘与胜负一致。", flush=True)

    a.click("好友")
    a.click(friend_b)
    a.click_scrolled("解除配对")
    a.wait_text("解除配对？")
    a.click("解除配对")
    roster({friend_c})
    a.screenshot("friends-after-remove.png")
    b.click_scrolled("进入棋桌")
    b.click_scrolled("邀请好友")
    b.wait_text("邀请未送达")
    invite(c, friend_c, choose=False, screenshot="friends-c-after-remove.png")
    print("通过：A 解除 B 后拒收 B 的邀请，C 仍能正常受邀、同步落子和结算。", flush=True)
    if scan_error is not None:
        raise DriverError("三设备联机已通过，但摄像头扫码未通过。")


def turn_order(a, b, turn="轮到你落子"):
    """Friend matches deal the sides at random: the device that moves first, then the other one."""
    first, second = poll(f"一台设备显示「{turn}」", lambda: next(
        (pair for pair in ((a, b), (b, a)) if pair[0].find(turn) is not None), None))
    second.wait_text(turn.replace("你", "对手"))
    print(f"本局 {first.name} 先手。", flush=True)
    return first, second


def resume_guest(a, b, game, screenshot):
    b.board(1, game)
    pid = b.adb("shell", "pidof", APP).strip()
    b.adb("shell", "input", "keyevent", "KEYCODE_HOME")
    a.wait_text("正在重新连接", 35)
    a.board(1, game)
    a.screenshot(screenshot)
    b.start()
    if b.adb("shell", "pidof", APP).strip() != pid:
        raise DriverError("系统结束了后台对手进程，无法验证前后台恢复。")
    try:
        b.wait_text("轮到你落子", 45)
        a.wait_text("轮到对手落子", 45)
    except DriverError:
        for device in (a, b):
            device.screenshot(f"resume-{device.name}.png")
        raise


TOMATO = "e8413a"


def throw_tomato(device):
    device.click("互动")
    # The tile stays disabled until the last throw has cooled down.
    device.click("扔番茄")


def talk(a, b, moves):
    """B is to move. Words, a throw that covers the friend's screen, and the switch that turns those off."""
    a.click("互动")
    a.wait_text("扔番茄")
    a.screenshot("talk-tray.png")
    a.click("手下留情")
    b.wait_text("对手说：手下留情", 10)
    b.click("互动")
    b.click("让我想想")
    a.wait_text("对手说：让我想想", 10)

    board = b.board(moves)
    b.band_share(TOMATO)
    throw_tomato(a)
    deadline = time.monotonic() + 8
    while b.band_share(TOMATO) < 0.3:
        if time.monotonic() > deadline:
            raise DriverError("番茄没有糊住好友的棋盘")
    width, height, header_size, raw = b.raw_screen()
    # Tapping the covered board wipes the glass; it must not choose a point underneath.
    b.tap(board)
    if b.band_share(TOMATO) > 0.01 and b.band_share(TOMATO) > 0.01:
        raise DriverError("点一下没有擦掉番茄")
    b.save_raw(width, height, header_size, raw, "talk-tomato.png")
    if raw.count(bytes.fromhex(TOMATO) + b"\xff") < 0.2 * width * height:
        raise DriverError("番茄没有盖住大半个棋盘")
    b.wait_text("确认落子")
    b.board(moves)

    b.click("棋局操作")
    b.click("好友的大动画")
    b.click("返回")
    throw_tomato(a)
    shares = []
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        shares.append(b.band_share(TOMATO))
    if max(shares) > 0.03:
        raise DriverError(f"关闭大动画后番茄仍占棋盘 {max(shares):.0%}")
    b.click("棋局操作")
    b.click("好友的大动画")
    b.click("返回")
    print("通过：双向固定短句、番茄糊屏、点击擦掉且不误选棋盘、关闭好友大动画。", flush=True)


def play(a, b):
    a.click(pair(a, b))
    a.click("邀请玩五子棋")
    b.wait_text("收到五子棋邀请")
    b.screenshot("play-invite.png")
    b.click("接受邀请")
    a, b = turn_order(a, b)
    a.tap_cell(4, 7, 0)
    a.wait_text("确认 E8")
    a.screenshot("play-preview.png")
    a.tap_cell(4, 7, 0)
    resume_guest(a, b, "gomoku", "reconnecting.png")
    talk(a, b, 1)
    for j in range(1, 9):
        device, x, y = (a, 4 + j // 2, 7) if j % 2 == 0 else (b, 4 + j // 2, 8)
        device.play(x, y, j)
    a.wait_text("你赢了")
    b.wait_text("对手赢了")
    for device in (a, b):
        device.board(9)
    a.screenshot("match-result.png")
    b.click("互动")
    b.click("打得漂亮")
    a.wait_text("对手说：打得漂亮", 10)
    print("通过：双设备配对、好友接受正式邀请、落子、退到后台后同步恢复、黑棋连五与双方一致结算，终局后仍能互动。", flush=True)

    for device in (a, b):
        device.click("回游戏列表")
    a.click("进入棋桌")
    a.click("创建邀请码房间")
    room_code = a.share_code("分享邀请码")
    b.click_scrolled("输入游戏邀请码")
    b.enter_code(room_code)
    b.click("加入对局")
    turn_order(a, b)
    b.click("认输")
    b.click("确认认输")
    a.wait_text("你赢了")
    b.wait_text("对手赢了")
    print("通过：单次游戏邀请码独立开局并同步认输结果。", flush=True)


def games(a, b):
    a.click(pair(a, b))
    a.click("邀请玩黑白棋")
    b.wait_text("收到黑白棋邀请")
    b.click("接受邀请")
    a, b = turn_order(a, b)
    a.wait_text("2 子 · 当前回合")
    a.wait_text("2 子")
    a.screenshot("reversi-opening.png")
    a.tap_cell(0, 0, 0, "reversi")
    poll("黑白棋标记 A1 为不可落子", lambda: any("A1 · 不可落子" in text(n) for n in a.nodes()))
    # Compose may expose the text child as enabled even when its button is disabled.
    a.tap(a.wait_text("确认落子"))
    for device in (a, b):
        device.board(0, "reversi")
    a.play(3, 2, 0, "reversi")  # D3 flips D4 from white to black.
    for device in (a, b):
        device.wait_text("4 子")
        device.wait_text("1 子 · 当前回合")
    resume_guest(a, b, "reversi", "reversi-reconnecting.png")
    b.tap_cells(((2, 2), (2, 2)), 1, "reversi")  # C3 flips D4 back to white along the C3–E5 diagonal.
    for device in (a, b):
        device.board(2, "reversi")
        device.wait_text("3 子")
        device.wait_text("3 子 · 当前回合")
    a.screenshot("reversi-move.png")
    b.click("认输")
    b.click("确认认输")
    a.wait_text("你赢了")
    b.wait_text("对手赢了")
    print("通过：黑白棋好友邀请、非法落点禁用、双向翻子、前后台恢复及同步认输。", flush=True)

    for device in (a, b):
        device.click("回游戏列表")
    a.click("井字棋")
    a.click("查看规则")
    a.wait_text("井字棋规则")
    a.click("知道了")
    a.click("创建邀请码房间")
    room_code = a.share_code("分享邀请码")
    if not room_code.startswith("QJ-G2.tic-tac-toe."):
        raise DriverError("井字棋房间没有生成带游戏类型的邀请码。")
    b.click_scrolled("输入游戏邀请码")
    b.enter_code(room_code)
    b.click("加入对局")
    a, b = turn_order(a, b)
    for j, (device, x, y) in enumerate(((a, 0, 0), (b, 0, 1), (a, 1, 0), (b, 1, 1), (a, 2, 0))):
        device.play(x, y, j, "tic-tac-toe")
    a.wait_text("你赢了")
    b.wait_text("对手赢了")
    for device in (a, b):
        device.board(5, "tic-tac-toe")
        device.wait_text("叉方连成三子。")
    a.screenshot("tic-tac-toe-result.png")
    a.click("再约一局")
    b.click("收到井字棋邀请")
    b.click("接受邀请")
    for device in (a, b):
        device.board(0, "tic-tac-toe")
    print("通过：井字棋邀请码开局、三连胜负一致，结算页可直接接受同游戏再邀。", flush=True)


def games_new(a, b):
    def opening(game):
        for device in (a, b):
            device.wait_text(NEW_GAMES[game])
            device.board(0, game)
        return turn_order(a, b)

    def settled(game, moves):
        for device, outcome in ((a, "你赢了"), (b, "对手赢了")):
            device.wait_text(outcome)
            device.board(moves, game)

    pair(a, b)
    for device in (a, b):
        device.click("游戏")
    a.click_scrolled("四子棋")
    a.wait_text("四子棋棋桌")
    a.click_scrolled("创建邀请码房间")
    room_code = a.share_code("分享邀请码")
    if not room_code.startswith("QJ-G2.connect-four."):
        raise DriverError("四子棋房间没有生成带游戏类型的邀请码。")
    b.click_scrolled("输入游戏邀请码")
    b.enter_code(room_code)
    b.click("加入对局")
    a, b = opening("connect-four")
    for ply in range(7):
        device, column = (a, 0) if ply % 2 == 0 else (b, 1)
        device.wait_text("轮到你落子")
        row = 5 - ply // 2
        device.drop(column, row, ply)
        for peer in (a, b):
            peer.board(ply + 1, "connect-four", last_move=coordinate((column, row)))
    settled("connect-four", 7)
    for device in (a, b):
        device.wait_text("红方连成四子。")
    a.screenshot("connect-four-result.png")
    print("通过：四子棋从详情创建邀请码房，两端逐手同步，红方竖连四子后胜负一致。", flush=True)

    for device in (a, b):
        device.click_scrolled("回游戏列表")
    a.click_scrolled("中国象棋")
    a.wait_text("中国象棋棋桌")
    a.click_scrolled("邀请好友")
    b.wait_text("收到中国象棋邀请")
    b.screenshot("xiangqi-invite.png")
    b.click("接受邀请")
    a, b = opening("xiangqi")
    # Two red cannons coordinate to checkmate on the seventh ply.
    moves = (
        ((1, 7), (4, 7)),  # B8 → E8
        ((1, 2), (1, 5)),  # B3 → B6
        ((4, 7), (4, 3)),  # E8 → E4
        ((7, 0), (6, 2)),  # H1 → G3
        ((7, 7), (4, 7)),  # H8 → E8
        ((1, 5), (4, 5)),  # B6 → E6
        ((4, 7), (4, 5)),  # E8 → E6
    )
    for ply, (source, destination) in enumerate(moves):
        device = a if ply % 2 == 0 else b
        device.wait_text("轮到你落子")
        device.move_piece(source, destination, ply)
        for peer in (a, b):
            peer.board(ply + 1, "xiangqi", last_move=f"{coordinate(source)} → {coordinate(destination)}")
        if ply == 2:
            a.screenshot("xiangqi-move.png")
    settled("xiangqi", len(moves))
    for device in (a, b):
        device.wait_text("将死，红方获胜。")
    a.screenshot("xiangqi-result.png")
    print("通过：中国象棋从详情发起好友邀请，两端逐手同步，七手将死后胜负一致。", flush=True)


def quoridor_board(device):
    return poll(f"{device.name} 步步为营棋盘", lambda: next(
        (n for n in device.nodes() if n.get("content-desc", "").startswith("步步为营棋盘")), None))


def quoridor_tap(device, x, y, *, flipped=False, wall=False):
    board = quoridor_board(device)
    x0, y0, x1, y1 = bounds(board)
    x, y = x + (1 if wall else .5), y + (1 if wall else .5)
    if flipped:
        x, y = 9 - x, 9 - y
    device.adb("shell", "input", "tap", round(x0 + x * (x1 - x0) / 9), round(y0 + y * (y1 - y0) / 9))


def quoridor_confirm(device, *, wall=False):
    if device.click_scrolled("确认放墙" if wall else "确认移动"):
        device.scroll_to_top()


def quoridor_solo(a):
    for difficulty in ("简单", "普通", "困难"):
        a.click_scrolled("步步为营")
        a.wait_text("步步为营棋桌")
        a.click_scrolled("人机对战")
        a.wait_text("步步为营 · 人机对战")
        a.click(difficulty)
        a.click("开始对局")
        a.wait_text(f"人机 · {difficulty}")
        a.wait_text("轮到你行动")
        a.wait_text("第 0 手")
        if a.click_scrolled("放墙"):
            a.scroll_to_top()
        quoridor_tap(a, 0, 0, wall=True)
        a.wait_text("第 0 手")
        quoridor_confirm(a, wall=True)
        a.wait_text("第 2 手", 60)
        a.wait_text("轮到你行动")
        a.wait_text("余墙 9")
        first_target = min(quoridor_targets(a.nodes()), key=lambda c: (c[1], abs(c[0] - 4)))
        quoridor_tap(a, *first_target)
        quoridor_confirm(a)
        a.wait_text("第 4 手", 60)
        a.wait_text("轮到你行动")
        a.screenshot(f"solo-quoridor-{difficulty}-match.png")
        if difficulty == "简单":
            quoridor_solo_finish(a)
            a.screenshot("solo-quoridor-result.png")
        else:
            a.resign()
            a.wait_text("AI 赢了")
        a.click_scrolled("回游戏列表")
        print(f"通过：步步为营 · {difficulty} 断网开局、放墙、走棋、AI 应手并结算。", flush=True)
    a.wait_offline()


def quoridor_solo_finish(a):
    # Read the legal targets offered to a player. Favor progress toward the far
    # baseline, but visit a blocked branch less often.
    ready = {"轮到你行动", "你赢了", "AI 赢了", "这局和了"}
    visits = {}

    def board_state():
        nodes = a.nodes()
        status = {text(n) for n in nodes} & ready
        return (nodes, status) if status else None

    for _ in range(56):
        nodes, status = poll("AI 应手后可行动或结算", board_state, 45)
        if status & {"你赢了", "AI 赢了"}:
            a.wait_text("先抵达对面底线。")
            return
        if "这局和了" in status:
            raise DriverError("试打以和局结束，未走到目标线")
        cell = min(quoridor_targets(nodes), key=lambda c: (c[1] * 3 + visits.get(c, 0) * 5, abs(c[0] - 4), c[0]))
        visits[cell] = visits.get(cell, 0) + 1
        quoridor_tap(a, *cell)
        quoridor_confirm(a)
    raise DriverError("离线试打在限定步数内未抵达底线")


def quoridor_targets(nodes):
    for node in nodes:
        label = node.get("content-desc", "")
        if label.startswith("步步为营棋盘") and "，可移动至 " in label:
            coords = re.findall(r"([A-I])([1-9])", label.split("，可移动至 ", 1)[1])
            if coords:
                return [(ord(col) - ord("A"), int(row) - 1) for col, row in coords]
    raise DriverError("读屏树中未找到步步为营可移动格")


def quoridor_online(a, b):
    friend = pair(a, b)
    for device in (a, b):
        device.click("游戏")
    a.click_scrolled("步步为营")
    a.wait_text("步步为营棋桌")
    invite_from_game(a, friend)
    b.wait_text("收到步步为营邀请")
    b.click("接受邀请")
    for device in (a, b):
        device.wait_text("第 0 手")
        quoridor_board(device)
    a, b = turn_order(a, b, "轮到你行动")
    if a.click_scrolled("放墙"):
        a.scroll_to_top()
    quoridor_tap(a, 0, 0, wall=True)
    quoridor_confirm(a, wall=True)
    b.wait_text("第 1 手")
    b.wait_text("轮到你行动")
    b.click_scrolled("放墙")
    b.click_scrolled("竖墙")
    b.scroll_to_top()
    quoridor_tap(b, 0, 0, flipped=True, wall=True)
    poll("交叉墙被拒绝", lambda: any("交叉" in text(n) for n in b.nodes()))
    b.wait_text("第 1 手")
    b.screenshot("quoridor-invalid-wall.png")
    quoridor_tap(b, 1, 0, flipped=True, wall=True)
    quoridor_confirm(b, wall=True)
    for device in (a, b):
        device.wait_text("第 2 手")
        poll(f"{device.name} 显示双方各 9 堵墙", lambda: sum(text(n) == "余墙 9" for n in device.nodes()) == 2)
    pid = b.adb("shell", "pidof", APP).strip()
    b.adb("shell", "input", "keyevent", "KEYCODE_HOME")
    a.wait_text("正在重新连接", 35)
    a.wait_text("第 2 手")
    b.start()
    if b.adb("shell", "pidof", APP).strip() != pid:
        raise DriverError("系统结束了后台对手进程，无法验证前后台恢复")
    a.wait_text("轮到你行动", 60)
    b.wait_text("轮到对手行动", 60)
    for device in (a, b):
        device.wait_text("第 2 手")
    for ply, i in enumerate((67, 13, 58, 22, 49, 31, 40, 49, 31, 58, 22, 67, 13, 76), 3):
        second = ply % 2 == 0
        device = b if second else a
        device.wait_text("轮到你行动")
        quoridor_tap(device, i % 9, i // 9, flipped=second)
        quoridor_confirm(device)
        (a if second else b).wait_text(f"第 {ply} 手")
    for device, outcome in ((a, "对手赢了"), (b, "你赢了")):
        device.wait_text(outcome)
        device.wait_text("先抵达对面底线。")
        device.wait_text("第 16 手")
        device.screenshot(f"quoridor-online-{device.name}-result.png")
        device.click_scrolled("回游戏列表")
    a.click_scrolled("步步为营")
    a.click_scrolled("创建邀请码房间")
    room = a.share_code("分享邀请码")
    if not room.startswith("QJ-G2.quoridor."):
        raise DriverError("步步为营房间没有生成带游戏类型的邀请码。")
    b.click_scrolled("输入游戏邀请码")
    b.enter_code(room)
    b.click("加入对局")
    turn_order(a, b, "轮到你行动")
    b.resign()
    a.wait_text("你赢了")
    b.wait_text("对手赢了")
    print("通过：步步为营好友邀请、横竖墙、非法交叉预览、前后台重连、16 手自然胜负同步及邀请码开局。", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("smoke", "relay", "relay-resume", "play", "games", "solo", "games-new", "solo-new",
                                         "friends", "solo-quoridor", "quoridor", "release"),
                        help="界面冒烟 / 旧中继回归 / 前台重连回归 / 棋类联调或离线验收 / 三设备配对联调 / 检查已打好的发布包")
    parser.add_argument("--apk", type=Path, help="release：已签名、含 x86_64 的发布版 APK")
    parser.add_argument("--core", type=Path, help="release：可选，放着已签名核心包（.jar 和 .json）的目录")
    parser.add_argument("--port-start", type=int, default=5554, help="并行验收时从不同的偶数 ADB 控制台端口开始挑选")
    args = parser.parse_args()
    if args.port_start not in range(5554, 5681, 2):
        parser.error("--port-start 需要 5554–5680 之间的偶数")
    if (args.mode == "release") != (args.apk is not None) or (args.core and args.mode != "release"):
        parser.error("--apk 和 --core 只用于 release，且 release 必须指定 --apk")
    offline = args.mode in ("solo", "solo-new", "solo-quoridor")
    address = os.environ.get("QIJIAN_TEST_RELAY", "")
    if not offline and args.mode not in ("smoke", "release") and not re.fullmatch(
            r"https://(?:[A-Za-z0-9.-]+|\[[0-9A-Fa-f:]+\])(?::[0-9]{1,5})?/?", address):
        parser.error("联机测试需用 QIJIAN_TEST_RELAY 指定可用的 HTTPS 中继根地址")
    out = Path(tempfile.mkdtemp(prefix="my-board-games-run-"))
    print(f"结果目录：{out.as_posix()}", flush=True)
    try:
        sdk = Sdk(args.port_start)
        if args.apk is None:
            sdk.build()
        with ExitStack() as stack:
            # Use the exact same staged build even if Gradle later cleans its outputs.
            stage = Path(stack.enter_context(tempfile.TemporaryDirectory(prefix="mbg-apk-")))
            apk = Path(shutil.copyfile(args.apk or APK, stage / "test.apk"))
            a = Device(sdk, "a", out)
            a.launch(stack, apk, offline=offline)
            if args.mode == "smoke":
                smoke(a)
            elif args.mode == "release":
                release(a, args.core)
            elif offline:
                {"solo": solo, "solo-new": solo_new, "solo-quoridor": quoridor_solo}[args.mode](a)
            elif args.mode == "friends":
                configure_relay(a, address)
                friends_three(a, sdk, stack, apk, address)
            elif args.mode == "relay-resume":
                relay_resume(a, address)
            else:
                b = Device(sdk, "b", out)
                b.launch(stack, apk)
                for device in (a, b):
                    configure_relay(device, address)
                {"relay": relay, "play": play, "games": games, "games-new": games_new,
                 "quoridor": quoridor_online}[args.mode](a, b)
    except DriverError as error:
        print(f"联调失败：{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")
    sys.exit(main())
