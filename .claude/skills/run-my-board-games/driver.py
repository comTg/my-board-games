"""Build and exercise the Android UI on disposable emulators (Python stdlib only)."""

import argparse
from contextlib import ExitStack
import os
from pathlib import Path
import re
import socket
import subprocess
import sys
import tempfile
import time
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[3]
APP = "org.boardgames.prototype"
ACTIVITY = APP + "/.MainActivity"
APK = ROOT / "app/build/run-skill/outputs/apk/debug/app-debug.apk"
IMAGE = "system-images;android-36;default;x86_64"
CODE = re.compile(r"MBG1\.[A-Za-z0-9_-]+")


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
    def __init__(self):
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
        self.command(wrapper, "-I", Path(__file__).with_name("smoke.gradle"),
                     "-PandroidAbis=x86_64", ":app:assembleDebug", timeout=1200)
        if not APK.is_file():
            raise DriverError("Gradle 未生成调试 APK")

    def free_port(self):
        devices = self.command(self.adb, "devices").decode("utf-8", errors="replace")
        for port in range(5554, 5681, 2):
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

    def adb(self, *args, timeout=25):
        return self.sdk.command(self.sdk.adb, "-s", self.serial, *args, timeout=timeout)

    def launch(self, stack):
        scratch = stack.enter_context(tempfile.TemporaryDirectory(prefix="mbg-avd-", ignore_cleanup_errors=True))
        env = dict(self.sdk.env, ANDROID_AVD_HOME=scratch)
        run((self.sdk.avdmanager, "create", "avd", "--name", self.avd, "--package", IMAGE,
             "--device", "pixel_6"), env=env, input_data=b"no\n", timeout=90)
        port = self.sdk.free_port()
        self.serial = f"emulator-{port}"
        logfile = stack.enter_context((self.out / f"emulator-{self.name}.log").open("wb"))
        self.process = subprocess.Popen(
            [str(self.sdk.emulator), "-avd", self.avd, "-port", str(port), "-no-window", "-no-audio",
             "-no-snapshot", "-no-boot-anim", "-gpu", "swiftshader"],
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
        self.adb("install", "-r", APK, timeout=150)
        self.start()
        self.wait_text("好友联机测试", 45)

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
        result = self.adb("shell", "am", "start", "-W", "-n", ACTIVITY)
        if b"Status: ok" not in result:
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
        node = self.wait_text(label)
        if node.get("enabled") != "true":
            raise DriverError(f"{self.name} 的「{label}」不可点击")
        self.tap(node)

    def enter_code(self, code):
        if not CODE.fullmatch(code):
            raise DriverError("拒绝将未知格式的文本传给 ADB input")
        editor = poll(f"{self.name} 出现邀请码输入框", lambda: next(
            (n for n in self.nodes() if n.get("class") == "android.widget.EditText"), False,
        ))
        self.tap(editor)
        self.adb("shell", "input", "text", code, timeout=35)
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

    def share_code(self):
        self.click("分享邀请")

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

    def screenshot(self, name):
        # Only capture the controlled emulator; no personal device or ingress token is in shot.
        if not self.nodes():
            raise DriverError("不在测试应用界面，拒绝截图")
        png = self.adb("exec-out", "screencap", "-p")
        if not png.startswith(b"\x89PNG\r\n\x1a\n"):
            raise DriverError("截图不是有效的 PNG")
        (self.out / name).write_bytes(png)


def text(node):
    return node.get("text") or node.get("content-desc") or ""


def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))


def smoke(a):
    a.click("加入房间")
    a.enter_code("MBG1.A")
    a.click("加入并发送回显")
    a.wait_text("邀请码编码无效")
    a.screenshot("smoke.png")
    print("通过：加入界面可输入，且应用拒绝无效邀请码。")


def relay(a, b):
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
    b.wait_text("已配对设备")
    a.wait_text("好友在线", 35)
    a.click("邀请玩五子棋")
    a.wait_text("邀请已送达")
    b.wait_text("收到五子棋邀请")
    a.screenshot("invite-delivered.png")
    b.screenshot("invite-received.png")
    print("通过：配对可跨重启保留、状态从离线恢复在线、应用内邀请送达。")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("smoke", "relay"), help="本地界面冒烟 / 真实 IP 中继双模拟器联调")
    args = parser.parse_args()
    out = Path(tempfile.mkdtemp(prefix="my-board-games-run-"))
    print(f"结果目录：{out.as_posix()}", flush=True)
    try:
        sdk = Sdk()
        sdk.build()
        with ExitStack() as stack:
            a = Device(sdk, "a", out)
            a.launch(stack)
            if args.mode == "smoke":
                smoke(a)
            else:
                b = Device(sdk, "b", out)
                b.launch(stack)
                relay(a, b)
    except DriverError as error:
        print(f"联调失败：{error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")
    sys.exit(main())
