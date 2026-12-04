---
name: run-my-board-games
description: 构建、启动、操作和截图 Android 棋类联机原型。Use to build, run, test, drive, or screenshot my-board-games, including ADB, 模拟器、建房、配对、在线状态、中继回显和好友邀请联调。
---

从项目根目录运行 Python 驱动。它用 ADB 操作实际 Compose 界面，自动构建 x86_64 APK、创建临时 Android 36 模拟器、安装、点击、截图和关机。不会复用现有 AVD、选取已连接的真机，或覆盖常用调试 APK。

## 先跑本地界面

```bash
python -I .claude/skills/run-my-board-games/driver.py smoke
```

打开加入房间页，输入无效邀请码并检查 UI 显示「邀请码编码无效」。不连接中继。读取命令输出的「结果目录」内的 `smoke.png` 确认界面，而不是只看退出码。

## 环境准备（已在 Windows 验证）

- Python 3.12（驱动只用标准库）、JDK 17（`JAVA_HOME` 指向 JDK 根目录）、Rust 和 `cargo` 在 `PATH`。在 Windows Git Bash 中给批处理工具传 Windows 路径；必要时用 `cygpath -w` 转换。
- 在 Android Studio SDK Manager 安装 Android SDK Platform 36、Build-Tools `36.0.0`、Platform-Tools、Emulator、Command-line Tools (latest)、NDK `28.2.13676358` 和 Android 36 的 `default/x86_64` 系统镜像。SDK 默认取 Windows 的 `%LOCALAPPDATA%/Android/Sdk`，也可用 `ANDROID_HOME` 指定。在本机使用 WHPX 加速；新 AVD 冷启动时，ADB 先显示 `offline` 是正常的，驱动等待 `sys.boot_completed`。

```bash
rustup target add x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
```

驱动调用 Gradle Wrapper，首次构建要能下载 Gradle 和依赖；生成的测试 APK 在 `app/build/run-skill/outputs/apk/debug/`，截图和模拟器日志放在系统临时目录。不要把完整模拟器日志贴到外部。

## 双模拟器中继回归

```bash
python -I .claude/skills/run-my-board-games/driver.py relay
```

此模式会连接应用配置的真实默认 IP 中继。双端关闭 UDP 直连，检查经中继回显；然后配对，让接收端切后台并重启，核对离线、恢复在线和邀请送达。驱动从 Android 系统分享页本地预览取一次性邀请码，不选分享目标，也不打印邀请码。读结果目录里的 `friend-offline.png`、`invite-delivered.png` 和 `invite-received.png`。两个 AVD 首次冷启动需几分钟。

## Rust 测试

```bash
cargo test --manifest-path native/Cargo.toml --locked
```

## 真机联调注意事项

- 有真机同时在线时，手动 ADB 操作须用 `-s` 指定序列号。曾遇到 OEM 真机上 `uiautomator dump` 返回 `Killed`；改为用 App 界面手工操作，不要把模拟器的坐标硬套到真机。
- 无线 ADB 推送双架构 APK 曾超时；真机单独用默认的 `arm64-v8a` 包。域名中继曾在模拟器建房时超时；先用默认 IP 区分中继连通问题和应用问题。双模拟器不替代两台真实手机分别用 Wi‑Fi 和移动数据的验收。
