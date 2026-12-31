# UU远程 LSP 增强（UU-Remote-LSP）

让 Android 版 **网易 UU远程** 更好用的 LSPosed 模块：在官方键盘、鼠标和连接设置之上补上更顺手的输入方式与更克制的默认行为。

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![libxposed API 102](https://img.shields.io/badge/libxposed-API%20102-3A7BFC)](https://github.com/libxposed/api)
![Current main: v2.1.1](https://img.shields.io/badge/main-v2.1.1-111114)

> 非官方项目，与网易无关。仅供 Android 逆向、Xposed 技术学习与个人研究使用；请遵守 UU远程 用户协议及相关法律。使用本模块可能违反服务条款，风险自负。

## 功能总览

| 功能 | 能做什么 |
|---|---|
| **全键盘电脑键盘** | 把远控「电脑键盘」页替换为完整布局：Esc、F1–F12、符号、导航簇、方向键和小键盘；支持组合键与多指输入。 |
| **长按连发 / 持续按住** | 字母、数字、方向键、退格等可按住连续输入；键盘顶部可关闭「长按连发」，游戏里需要一直按住按键时只保持按下。 |
| **桌面鼠标模式（实验性）** | 提供跟随 UU、本地鼠标、远程鼠标、智能鼠标四种选择，分别控制光标由哪一端绘制以及移动方式。 |
| **局域网感知的安全中转** | 新会话默认开启安全中转，但先确认线路：局域网直连不自动开启，外网连接才补开，手动选择始终优先。 |
| **提示与更新拦截** | 可分别屏蔽被控端更新、显卡驱动过低、隐私防护、网络不佳等提示；只拦截自身的强制更新弹窗。 |

所有功能都由模块设置页中的总开关和独立开关控制，默认开启；鼠标模式默认「跟随 UU远程」。

## 环境要求

| 项目 | 要求 |
|---|---|
| Android | 9 及以上（minSdk 26，targetSdk 35） |
| 框架 | **LSPosed 2.2+**，支持 **libxposed API 102**；不兼容旧版 libxposed API 82 / LSPosed 1.9.x |
| 作用域 | 仅 `com.netease.uuremote`（`staticScope=true`） |
| UU远程 | 原功能以 **4.52.0** 为基线；鼠标模式按 **4.53.1** 适配；键盘长按对照 **4.53.0** 发送接口核验 |

UU远程 更新后混淆类名和内部字段可能变化，升级目标 App 前请先查看最新验证范围。

## 安装与启用

1. 获取与目标版本匹配的 APK：可从 [Releases](https://github.com/233255277/UU-Remote-LSP/releases) 下载已发布版本，或按下文「构建」从源码生成。`main` 分支可能领先于已发布版本。
2. 安装模块 App，在 LSPosed 管理器中启用「UU远程 LSP 增强」，作用域勾选 **UU远程**。
3. 强行停止 UU远程 后重新打开，使 Hook 与配置生效；不需要重启手机。
4. 打开模块 App 设置页调整开关或鼠标模式。多数改动需重新打开 UU远程；鼠标模式需重启后重新建立普通电脑桌面会话。

**签名说明：** 官方 Release 使用维护者私有签名，仓库不包含对应密钥；自行构建的 APK 使用你的签名，通常无法直接覆盖官方 Release，需先卸载旧模块再安装。卸载前请确认没有依赖同一包名的数据。

## 使用说明

### 全键盘与长按

远控进入「电脑键盘」后即可看到模块的全键盘。顶部提供「组合键模式」和「长按连发」两个开关，右侧显示当前锁存状态。

- **轻点**：始终只发送一次按下和松开。
- **长按连发**：默认开启。普通键按住约 **400 ms** 后开始连发，目标间隔 **60 ms**；多指分别计时。每次连发以成对的松开 / 按下事件发送，避免发送端按键计数失衡。
- **持续按住**：需要一直按住 W、方向键等时，在键盘顶部关闭「长按连发」。按住期间不会重复输入，直到抬手。该开关在每次新建键盘视图时恢复默认开启。
- **组合键**：组合键模式下，修饰键可点击锁存。Shift 可配合普通键连发；Ctrl、Alt、Win 组合的快捷键不连发。
- **不连发的特殊键**：修饰键、Caps/Scroll/Num Lock、F1–F12、Esc、Insert、Menu、PrtScr、Pause 等。
- **释放保护**：明显滑出按键、切换键盘模式或侧栏、切页、失焦、隐藏视图、父布局接管触摸时，会停止对应连发并补发松开事件；切换侧栏只释放被隐藏一侧的按键。

### 桌面鼠标模式（实验性）

在模块设置页的「电脑远控 · 鼠标模式」中选择，修改后彻底退出并重新打开 UU远程，再发起普通电脑桌面远控。使用触屏操作时，请在 UU远程 内选择「鼠标指针」；「屏幕触控 / 鼠标指针」是输入方式，并不决定光标由哪端绘制。

| 模式 | 光标位置与移动方式 | 适合场景 |
|---|---|---|
| **跟随 UU远程（默认）** | 不介入，保留官方原生策略 | 日常使用、出现兼容问题时回退 |
| **本地鼠标** | 安卓端绘制；保留本地指针，不采集被控端光标，关闭当前会话的相对位移分支 | 更在意跟手性和低操作延迟 |
| **远程鼠标** | 被控端把光标画进画面；隐藏安卓本地指针，使用相对位移发送移动 | 需要被控端光标的软件或游戏；显示会受网络延迟影响 |
| **智能鼠标** | 交给 UU 原生自适应：普通桌面使用本地光标，部分隐藏指针的场景切换为相对移动 | 兼顾本地操作和兼容性 |

**注意：**

- 仅作用于普通电脑桌面会话；只观看、投屏等模式不修改光标采集策略。
- 远程、智能模式依赖被控端支持「智能鼠标」；不支持时沿用 UU 原生行为。
- 模块只调整当前会话状态，不覆盖 UU 自己保存的 `smart_mouse` 设置。
- 鼠标模式仍在实验阶段，尚未在真实电脑上完成光标绘制、游戏兼容性和外接鼠标的端到端验证；如遇指针异常，请切回「跟随 UU远程」并重启 UU。

### 局域网感知的安全中转

对应模块开关「默认启用安全中转连接」。模块读取 UU 为当前会话上报的线路统计，而不是根据 Wi-Fi 名称或 IP 网段猜测：

- 确认是**局域网直连**：不自动开启，保留原生设置。
- 确认是**非局域网连接**：最多自动开启一次「使用安全中转连接」。
- 线路尚未确定：先等待，不提前切换连接方式。
- 用户曾在当前会话手动切换：尊重手动选择，模块不再自动覆盖。
- 每个远控会话独立判断；找不到对应线路接口时不会自动切换。

### 提示与更新拦截

以下开关各自独立，可按需关闭：

| 开关 | 作用范围 |
|---|---|
| 被控端 UU远程 更新提示 | 拦截气泡、倒计时及「被控端版本过低」弹窗 |
| 被控端显卡驱动提示 | 拦截「显卡驱动版本过低」类卡顿诊断提示 |
| 隐私防护提示 | 拦截隐私安全状态条、未设置防窥模式提醒及隐私防护引导弹窗 |
| 网络不良 / 换网提示 | 拦截 3 类网络不佳 / 换网提示 |
| UU远程 自身强制更新 | 只拦截 FORCE 类型（仅能「关闭应用」）的强制弹窗；普通更新提示保留，可选择暂不更新 |

## 兼容性与验证

以下是当前仓库已有的验证依据，**不等同于对所有设备和版本完成端到端验收**：

| 范围 | 已完成 | 未完成 / 风险 |
|---|---|---|
| 全键盘长按（v2.1.1） | MuMu 安卓 15 上以实际 `FullKeyboardView` 和模拟触摸事件完成 50 项断言；对照 UU Android 4.53.0 的按键编码与发送接口 | 未连接真实电脑验证远端键盘输入与游戏表现 |
| 桌面鼠标模式（v2.1.0） | 对照 UU Android 4.53.1 的混淆类名与调用路径；MuMu 独立回调测试 53 项通过 | 未实测真实电脑的光标绘制、游戏兼容性和外接鼠标 |
| 局域网中转（v2.0.3） | 对照 UU Android 4.53.1 的会话统计回调；MuMu 独立回调测试 15 项通过 | 未在真实局域网 / 外网切换中端到端验证 |
| 原核心功能（v2.0.x） | v2.0.0 在 UU 4.52.0 真机上做过一次核心功能回归；v2.0.1/v2.0.2 隐私改动通过构建、签名、类定义和安装日志验证 | 自身强制更新弹窗未现场触发；隐私提示最终 UI 复测以对应 Release 说明为准 |

**其他限制：**

- 模块不包含、不修改 UU远程 本体，也不会绕过服务端的版本或功能限制。
- 目标 App 混淆后的类名、字段可能随版本变化；中转和鼠标相关 Hook 找不到匹配接口时会保留原生行为，全键盘替换则可能无法启用。
- 全键盘长按计时以安卓主线程为准；主线程繁忙时连发可能变慢，但不会积压补发旧事件。

## 构建

要求：**JDK 17**、Android SDK（platform 35、build-tools 35.0.0）；Gradle wrapper（8.13）与 libxposed API 102 / service jars 已在仓库中。

```bash
# 1. 准备本地签名（按 keystore.properties.example 注释生成 keystore）
cp keystore.properties.example keystore.properties

# 2. 如缺少 SDK 或依赖，可运行准备脚本（默认路径按项目开发环境设置，可用环境变量覆盖）
bash scripts/bootstrap.sh

# 3. 构建 release
./build.sh
# 输出：app/build/outputs/apk/release/app-release.apk

# 4. 校验签名、META-INF/xposed 元数据与 libxposed 类打包边界
bash scripts/verify-apk.sh
```

- `keystore.properties`、`keystore/`、`local.properties` 已被 `.gitignore` 忽略，请勿提交。
- ARM64 Linux 上如果 SDK 自带的 x86_64 aapt2 不可执行，请使用静态 aarch64 aapt2；路径由 `gradle.properties` 的 `android.aapt2FromMavenOverride` 配置，也可用环境变量或对应平台工具覆盖。在非 ARM64 环境构建时，请改回本机可执行的 aapt2。
- 也可以直接用 Android Studio 打开工程并按自己的签名配置构建；在 Windows 上可使用 `gradlew.bat :app:assembleRelease`。

## 配置项

配置保存在 libxposed RemotePreferences 的 `uu_lsp_prefs` 组。设置页通过 XposedProvider / XposedService 读写，Hook 侧通过 `XposedInterface.getRemotePreferences` 只读获取。

| key | 默认值 | 说明 |
|---|---|---|
| `enabled` | `true` | 总开关 |
| `full_keyboard` | `true` | 全键盘替换与长按连发 |
| `safe_relay` | `true` | 仅非局域网新会话默认开启安全中转 |
| `desktop_mouse` | `follow` | 鼠标模式：`follow` 跟随 / `local` 本地 / `remote` 远程 / `smart` 智能 |
| `hide_peer_update` | `true` | 屏蔽被控端 UU远程 更新提示 |
| `hide_gpu_driver` | `true` | 屏蔽被控端显卡驱动提示 |
| `hide_privacy` | `true` | 屏蔽隐私防护提示 |
| `hide_network_hint` | `true` | 屏蔽网络不良 / 换网提示 |
| `hide_self_force_update` | `true` | 只屏蔽自身强制更新弹窗 |

## 源码结构

| 文件 / 目录 | 职责 |
|---|---|
| `ModuleMain.java`, `HookInstaller.java` | libxposed API 102 入口与 Hook 安装 |
| `XposedRuntime.java`, `HookCallback.java`, `HookParam.java` | Hook 适配层与回调封装 |
| `FullKeyboardView.java`, `KeyboardHooks.java` | 全键盘视图、长按计时与触摸/发送集成 |
| `MouseHooks.java` | 桌面鼠标模式与光标采集/本地指针联动 |
| `RelayHooks.java` | 按会话统计判断线路并控制安全中转 |
| `PromptHooks.java`, `SelfUpdateHooks.java` | 提示屏蔽与强制更新拦截 |
| `SettingsActivity.java`, `RemotePrefsClient.java` | 模块设置页与远程配置客户端 |
| `TargetPrefs.java`, `ModulePrefs.java`, `ModuleInfo.java`, `HookUtil.java`, `ModuleLog.java` | 配置、工具与日志 |
| `app/src/main/resources/META-INF/xposed/` | libxposed 入口、模块属性与作用域 |
| `app/libs/` | libxposed API / service / interface 102 jars |
| `scripts/` | 构建环境准备与 APK 校验脚本 |

## 反馈与致谢

遇到问题时，请在 [Issues](https://github.com/233255277/UU-Remote-LSP/issues) 中提供 Android 版本、UU远程 版本、LSPosed / 框架版本、复现步骤与相关日志。涉及强制更新或隐私提示等难以现场触发的问题，也欢迎说明未验证项。

感谢这些上游项目与思路来源：

- [libxposed/api](https://github.com/libxposed/api)、[libxposed/service](https://github.com/libxposed/service)
- [LSPosed](https://github.com/LSPosed/LSPosed)
- [IDMask-libxposed102](https://github.com/wendaoliu048-ops/IDMask-libxposed102)
- [chxcodepro/uu-enhance-android](https://github.com/chxcodepro/uu-enhance-android)
- [lzhiyong/android-sdk-tools](https://github.com/lzhiyong/android-sdk-tools)

第三方依赖保留各自上游许可；项目原创代码采用 MIT 许可，详见 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
