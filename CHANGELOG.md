# 更新日志

本文件记录 UU远程 LSP 增强（UU-Remote-LSP）的版本变化、适配依据与发布包校验和。

## v2.1.1 — 2026-12-31（versionCode 9）

### 全键盘：长按与持续按住

- 新增「长按连发」：轻点输入一次；普通键按住约 400 ms 后以 60 ms 目标间隔连发。
- 支持字母、数字、符号、方向键、退格、删除、小键盘等；多指独立计时。
- 连发按“松开 → 按下”成对发送，保持发送端按键计数一致；Shift 可配合普通键连发，Ctrl / Alt / Win 快捷键与特殊键不连发。
- 键盘顶部可关闭「长按连发」，用于游戏中持续按住 W、方向键等；关闭后从按下到抬手只发送一对事件。
- 滑出按键、切页、失焦、隐藏视图、取消触摸或更换发送器时停止计时并补发松开；连发前再次检查视图可见性。

### 验证与说明

- MuMu 安卓 15 上以实际 `FullKeyboardView` 和模拟触摸事件完成 50 项断言，覆盖短按、连发、持续按住、多指、组合键、滑出与生命周期中断。
- 对照 UU远程 Android 4.53.0 的按键编码与发送接口；尚未连接真实电脑验证远端键盘输入。
- 当前仓库 `main` 的 v2.1.1 为本地源码构建版本，尚未作为 GitHub Release 附件发布；调试签名 APK 不保证与历史 Release 可覆盖安装。

## v2.1.0 — 2026-12-31（versionCode 8）

### 桌面鼠标模式（实验性）

- 模块设置新增「跟随 UU远程（默认）/ 本地鼠标 / 远程鼠标 / 智能鼠标」四种模式。
- 本地模式保留安卓端本地指针，不采集被控端光标；远程模式请求被控端把光标画进画面、隐藏本地指针并使用相对位移；智能模式启用 UU 原生自适应逻辑。
- 仅作用于普通电脑桌面会话，保留只观看、投屏等模式的捕获策略；不覆盖 UU 自己保存的 `smart_mouse` 开关。
- 鼠标模式按 UU远程 Android 4.53.1 适配；MuMu 上独立回调测试 53 项通过。尚未真实验证光标绘制、游戏兼容性与外接鼠标。

## v2.0.3 — 2026-12-31（versionCode 7）

### 局域网感知的安全中转

- 不再在新会话初始化时提前开启中转，改为等待 UU 上报当前会话线路。
- 读取 `StatsInfo.isLanConnection()`：局域网直连不自动开启；线路未知时等待；确认非局域网后最多自动开启一次。
- 用户手动选择优先；逐会话隔离，不按 Wi-Fi 名称或 IP 网段猜测线路。
- 对照 UU远程 Android 4.53.1；MuMu 独立回调测试 15 项通过。未在真实局域网 / 外网切换中做端到端验证。

## v2.0.2 — 2026-12-27（versionCode 6）

- 隐私提示：在旧界面 `H9.U.e()` 与新界面 `f9.J.e()` 两个 Presenter 入口跳过提醒；保留 `f9.b` 提示队列与旧 `com.remote.app.ui.view.c` 提示条的文案兜底。
- 验证：构建、签名、类定义与安装日志通过；隐私提示的最终 UI 复测以发布说明为准。
- 发布包：[uu-lsp-v2.0.2.apk](https://github.com/233255277/UU-Remote-LSP/releases/download/v2.0.2/uu-lsp-v2.0.2.apk)
- SHA-256：`4f5503a462968e972b303806c4f94056bab186fe6872a50b1c3d260ba486a892`

## v2.0.1 — 2026-12-27（versionCode 5）

- 隐私提示：新增新界面提示队列 `f9.b.b` 的隐私文案过滤；保留旧界面提示条过滤。
- 发布包：[uu-lsp-v2.0.1.apk](https://github.com/233255277/UU-Remote-LSP/releases/download/v2.0.1/uu-lsp-v2.0.1.apk)
- SHA-256：`75713b1a4bd3e65319f985a401aaedfb3124543af81dc5b5aeda9704620a9d00`

## v2.0.0 — 2026-12-27（versionCode 4）

- 从 legacy Xposed API 82 + New XSharedPreferences 迁移到 **libxposed API 102**。
- 配置改为 libxposed RemotePreferences（`uu_lsp_prefs`）：设置页通过 `XposedProvider` / `XposedService` 读写，Hook 侧通过 `XposedInterface.getRemotePreferences` 读取。
- 移除 legacy 入口、旧 `xposed_init`、PrefsProvider 与旧依赖。
- 功能：全键盘、默认安全中转、被控端更新 / 显卡驱动 / 网络 / 隐私提示屏蔽，以及仅拦截自身强制更新。
- 验证：在 UU 4.52.0 真机上做过核心功能回归；自身强制更新弹窗未现场触发。
- 发布包：[uu-lsp-v2.0.0.apk](https://github.com/233255277/UU-Remote-LSP/releases/download/v2.0.0/uu-lsp-v2.0.0.apk)
- SHA-256：`5d9567637fc21f3f5d24f9a8ab06ea39651d8e3632c6a7dc6c560b394f3e890d`

## v1.1.1 — 2026-12-27（versionCode 3，Legacy）

- 旧实现：Xposed API 82 + LSPosed New XSharedPreferences，已被 v2.x 取代。
- 功能：全键盘电脑键盘（切换页面时复位组合键）、默认安全中转、提示屏蔽与强制更新拦截。
- 发布包：[uu-lsp-v1.1.1-legacy.apk](https://github.com/233255277/UU-Remote-LSP/releases/download/v1.1.1/uu-lsp-v1.1.1-legacy.apk)（根据保留的 v1.1.1 源码重建，原始 APK 未留存）。
- SHA-256：`8b3ec4811cfa24704ad6478857c1ad609dcd5558a45f584ced21cdf1c1567f48`
- 注意：该版本不适用于移除 New XSharedPreferences 的新框架，请使用 v2.x。

更早的 v1.0.x 没有留存源码或 APK，无法恢复。

## 发布包与签名

- 历史 Release APK 使用维护者私有签名密钥，仓库不包含该密钥；校验和见各版本说明。
- 自行从源码构建的 APK 使用自己的签名；若签名不同，不能直接覆盖安装官方 Release，需要先卸载旧模块。
- `main` 分支可能包含尚未发布为 Release 的版本；使用前请核对提交记录与验证说明。
