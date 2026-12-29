---
name: run-my-board-games
description: 构建、启动、操作和截图 Android 棋类原型。Use to build, run, test, drive, or screenshot my-board-games, including ADB, 模拟器、离线人机对战、建房、配对、在线状态、中继回显和好友邀请联调。
---

从项目根目录运行 Python 驱动。它用 ADB 操作实际 Compose 界面，自动构建 x86_64 APK、创建临时 Android 36 模拟器、安装、点击、截图和关机。不会复用现有 AVD、选取已连接的真机，或覆盖常用调试 APK。

## 先跑本地界面

```bash
python -I .claude/skills/run-my-board-games/driver.py smoke
```

检查棋间首页、游戏详情、好友与邀请空状态，以及「添加好友」里的扫一扫、显示二维码和配对码输入入口；「中继设置」默认未配置并拒绝非 HTTPS 地址，未配置时不能开始联机诊断。此模式不连接中继。读取「结果目录」里的 `games.png`、`add-friend.png` 和 `smoke.png`，不只看退出码。

## 离线人机对战验收

```bash
python -I .claude/skills/run-my-board-games/driver.py solo
```

只启动一台临时模拟器。确认它是驱动创建的 AVD 后，在首次启动应用前开启飞行模式并关闭 Wi‑Fi 和移动数据，验证没有活动的默认网络；结束时再检查一次。此模式不访问公共中继。离线指模拟器，主机仍可能需要联网下载构建依赖。

黑白棋和井字棋逐一测试简单、普通、困难；五子棋验证简单档和切换到困难档。点一下预选，停至少一秒，再点同一处落子；等 AI 应手后检查轮到玩家，再确认认输显示「AI 赢了」。五子棋还检查改选和点已有棋子不会落子、确认按钮、续局、重开及困难档连续应手。读取结果目录里的 `solo-difficulty.png`、`solo-match.png`、`solo-result.png`、`solo-hard-gomoku.png` 及黑白棋和井字棋困难档的 `solo-reversi-*.png`、`solo-tic-tac-toe-*.png`。棋力差异与五子棋连续冲四由 JVM 战术单测验证。

## 新版五子棋双模拟器验收

联机对局随机分先后手，驱动先看哪台设备显示「轮到你落子」，再按实际先后手走棋。

所有双模拟器模式都需要通过 `QIJIAN_TEST_RELAY` 环境变量指定可用的 HTTPS 中继。驱动会在两台临时模拟器的「中继设置」录入配置，不把地址写进项目文件。

```bash
python -I .claude/skills/run-my-board-games/driver.py play
```

用 `QIJIAN_TEST_RELAY` 配置的中继配对两台干净模拟器：打开二维码页后，通过分享并粘贴配对码建立连接。接受正式邀请，操作棋盘，验证接收设备返回前台后继续及获胜结果一致；再用一次性游戏邀请码单独开局。对局中还会验证互动：双向发短句、扔番茄糊住对方大半个屏幕、点一下擦掉且不误选棋盘、关闭「好友的大动画」后只剩小号，以及终局后仍能发短句。动画没有文字，驱动按番茄的颜色占比判断。读取 `pair-confirm.png`、`play-invite.png`、`play-preview.png`（预选子应是己方颜色的半透明棋子）、`reconnecting.png`、`talk-tray.png`、`talk-tomato.png` 和 `match-result.png`。这不验证真实摄像头扫码或实际的 Wi-Fi／移动数据切换。

## 三台设备配对验收

```bash
python -I .claude/skills/run-my-board-games/driver.py friends
```

用 `QIJIAN_TEST_RELAY` 启动三台临时模拟器。B 的模拟摄像头读取 A 实际显示的二维码，C 则通过文本配对码加入。确认 A 重启后两位好友仍在，从五子棋详情分别邀请 B 和 C 并同步落子和结算；解除 B 后，拒绝 B 再次发出的邀请，C 仍能受邀开局。读取 `friends-scan-confirm.png`、`friends-two.png`、`friends-after-remove.png` 和 `friends-c-after-remove.png`。需要支持 `-camera-back imagefile:` 的 Android Emulator；不访问主机摄像头，也不代替真机拍摄验收。如果模拟摄像头未识别二维码，会改用文本码继续验证三设备联机，但最终仍报告扫码失败。

## 黑白棋和井字棋双模拟器验收

```bash
python -I .claude/skills/run-my-board-games/driver.py games
```

用`QIJIAN_TEST_RELAY` 配置的中继配对两台干净模拟器。黑白棋通过好友邀请开局，检查非法落点、翻子计数、返回前台后的同步和认输；井字棋通过带游戏类型的邀请码开局，检查三连胜负和同游戏再邀。读取 `reversi-opening.png`、`reversi-move.png` 和 `tic-tac-toe-result.png`。黑白棋自动跳过、自然终局与和局另由 JVM 规则测试覆盖。

## 四子棋和中国象棋验收

```bash
python -I .claude/skills/run-my-board-games/driver.py solo-new
python -I .claude/skills/run-my-board-games/driver.py games-new
```

- `solo-new` 只启动一台受控临时 AVD，首次启动应用前启用飞行模式、关闭 Wi‑Fi 和移动数据，验收结束时再确认没有活动的默认网络。两款游戏均从各自详情进入人机对战，逐一验证简单、普通、困难的玩家走棋、AI 应手和认输结算。读取 `solo-connect-four-match.png`、`solo-connect-four-result.png`、`solo-xiangqi-match.png` 和 `solo-xiangqi-result.png`（困难档）。此模式不访问公共中继。
- `games-new` 用`QIJIAN_TEST_RELAY` 配置的中继配对两台受控临时 AVD。四子棋从详情建房并用带游戏类型的一次性邀请码加入，验证重力落子和竖连四子的胜负；中国象棋从详情向已配对好友发邀请，双方轮流选棋、选目标并确认走棋，七手后由红方将死获胜。两盘都核对双方的已确认手数、最近一手和自然终局胜负。读取 `connect-four-result.png`、`xiangqi-invite.png`、`xiangqi-move.png` 和 `xiangqi-result.png`。

## 步步为营验收

```bash
python -I .claude/skills/run-my-board-games/driver.py solo-quoridor
python -I .claude/skills/run-my-board-games/driver.py quoridor
```

- `solo-quoridor`：断网从详情开三档，逐档确认放墙、走棋和 AI 应手；简单档走到一方抵达对面底线，另两档检查认输。
- `quoridor`：两台模拟器使用 `QIJIAN_TEST_RELAY` 指定的 HTTPS 中继。经二维码页分享文本配对码后，从详情发好友邀请；如出现「选择好友」，按配对时记录的设备尾号选择。检查后手旋转视角、横竖墙、非法交叉不换手、前后台重连和第 16 手自然结算，再检查一次性游戏邀请码开局。查看 `quoridor-invalid-wall.png` 和 `quoridor-online-a-result.png`、`quoridor-online-b-result.png`。摄像头扫码与多好友另跑 `friends`。
- 两种模式都要求 APK 含有步步为营；和 `smoke`、`friends` 一起运行可回归像素主题及现有配对流程。并行跑多组模拟器时，可分别传入 `--port-start 5570`、`--port-start 5580` 等不同偶数起点（5554–5680）。这个选项只分开模拟器端口，不隔离同一工作树的 Gradle 构建产物。

## 斗兽棋、点格棋、播棋验收

```bash
python -I core/src/test/python/classics.py solo
python -I core/src/test/python/classics.py online
```

两个入口复用本驱动和临时 AVD。`solo` 在断网下从三款详情分别开三档，简单档打到自然结算，普通／困难验证应手和认输。`online` 需要 `QIJIAN_TEST_RELAY`：双端从详情邀请，验证斗兽棋 21 手夺穴、点格棋连得时前后台重连后 8:8、播棋 34:14 清盘；每局之后还从对应详情创建邀请码房间并加入、认输。按顺序跑完三款可覆盖旧邀请码残留问题。查看结果目录下各棋种的开局和终局截图。脚本按读屏标签定位，不向外部分享邀请码。

## 炸飞机、翻翻棋、双人扫雷验收

```bash
python -I core/src/test/python/hidden.py solo
python -I core/src/test/python/hidden.py online
```

`solo` 验证未配对、无中继、断网下的三档开局，简单档自然结束再来一局，另两档检查应手与认输。`online` 需要 `QIJIAN_TEST_RELAY`：双端从详情邀请，第 2 手切后台再恢复，核对已揭晓内容，打到自然终局后再从对应详情创建邀请码房间、加入并认输。脚本只依赖公开读屏标签与己方手动布阵。检查结果目录中的 `planes-deploy.png`、各款 `*-opening.png`、`*-solo-result.png` 和双端 `*-a-result.png`、`*-b-result.png`。通信内容、重发和单局暗盘不变另由 JVM 的 `HiddenReplayTest` 验证。

## 冰湖对决、像素决斗、草地争夺战验收

```bash
python -I core/src/test/python/originals.py solo
python -I core/src/test/python/originals.py online
```

`solo` 在飞行模式、无中继、未配对时从详情进入三档，简单档打到自然结算并重开，普通和困难档检查 AI 应手与认输。`online` 需要 `QIJIAN_TEST_RELAY`。双端从详情邀请，冰湖和决斗在客机锁定、房主未出招时切后台重连，草地在第 2 手重连；逐局比对终局和胜负，另开邀请码房间并认输。查看各款 `*-opening.png`、`*-solo-result.png`、`*-a-result.png`、`*-b-result.png` 以及 `ice-locked.png`、`duel-locked.png`。锁定前不可见、乱序、重复和非法历史另由 JVM 的 `OriginalReplayTest` 验证。

## 联机断线恢复与表单验收

```bash
python -I core/src/test/python/recovery.py solo
python -I core/src/test/python/recovery.py online
```

`solo` 用无效测试文本验证邀请码和配对码旋转保留、重新进入清空。`online` 需要 `QIJIAN_TEST_RELAY`，仅对驱动创建的临时设备操作：冰湖锁定后重连，房主认输并切换到离线足球，客机补收胜局；播棋长时间断线后取消放弃、重试并确认放弃；指令足球短暂离线恢复再认输；草地对局中重启房主进程，客机自动解除占用后开离线扫雷。查看 `late-win.png`、`abandon.png`、`peer-gone.png`。乱序和未请求认输另由 `MatchRecoveryTest` 覆盖。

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

此模式会连接 `QIJIAN_TEST_RELAY` 配置的中继。双端关闭 UDP 直连，检查经中继回显；然后配对，让接收端切后台并重启，核对离线、恢复在线和邀请送达。驱动从 Android 系统分享页本地预览取一次性邀请码，不选分享目标，也不打印邀请码。读结果目录里的 `friend-offline.png`、`invite-delivered.png` 和 `invite-received.png`。两个 AVD 首次冷启动需几分钟。

## 中继前台恢复回归

```bash
python -I .claude/skills/run-my-board-games/driver.py relay-resume
```

用 `QIJIAN_TEST_RELAY` 指定的 HTTPS 中继启动一台临时模拟器。先确认首次保存地址后显示「已连接中继」，再进入「联机诊断」并返回，确认仍为「已连接中继」；最后按 Home，等待系统确认 Activity 已停止后重新启动，确认进程未变且再次显示「已连接中继」。此模式不建房，不显示邀请码。读取结果目录里的 `relay-resume-first.png`、`relay-resume-diagnostics.png` 和 `relay-resume-home.png`。

## 发布包启动检查

```bash
python -I .claude/skills/run-my-board-games/driver.py release --apk <已签名的发布版 APK> [--core <已签名核心包的目录>]
```

不构建，直接检查打好的包，APK 须含 `x86_64`。不带 `--core` 时检查随 APK 安装的核心包；带上时按手机下载后的样子放进应用目录，确认壳验签后运行的正是它。两种都会走一遍 `smoke` 的界面，并确认应用中途没有退出；带 `--core` 时还确认它通过了试用。发布流程在 Actions 里用的也是这个模式。核心包的签名须与 APK 里的 `qijianCoreKey` 对应，版本号要比 APK 高。

## Rust 测试

```bash
cargo test --manifest-path native/Cargo.toml --locked
```

## 真机联调注意事项

- 有真机同时在线时，手动 ADB 操作须用 `-s` 指定序列号。曾遇到 OEM 真机上 `uiautomator dump` 返回 `Killed`；改为用 App 界面手工操作，不要把模拟器的坐标硬套到真机。
- 无线 ADB 推送双架构 APK 曾超时；真机调试可用默认的 `arm64-v8a` 包。域名中继连接超时时，先检查配置和证书，再区分中继连通问题和应用问题。双模拟器不替代两台真实手机分别用 Wi‑Fi 和移动数据的验收。
