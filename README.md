# UU远程 LSP 增强（UU-Remote-LSP）

针对网易 UU远程（`com.netease.uuremote`）的 LSPosed 模块。v2.x 使用 **libxposed API 102** 和 RemotePreferences，原功能面向 UU远程 **4.52.0**，新增的鼠标模式面向 **4.53.1**。

> 非官方项目，与网易无关；仅供 Android 逆向 / Xposed 技术学习与研究，请遵守 UU远程 的用户协议和相关法律。使用本模块可能违反服务条款，风险自负。

## 版本

| 版本 | 类型 | 说明 |
|---|---|---|
| v2.1.1 | 本地调试签名（versionCode 9） | 全键盘长按连发、持续按住及多指释放保护 |
| v2.1.0 | 本地调试签名（versionCode 8） | 增加桌面鼠标模式选择（实验性，安卓 4.53.1） |
| v2.0.3 | 本地调试签名（versionCode 7） | 局域网直连不自动开启安全中转 |
| [v2.0.2](https://github.com/233255277/UU-Remote-LSP/releases/tag/v2.0.2) | 历史版本（versionCode 6） | 在旧/新界面隐私提示 Presenter 入口拦截提醒 |
| [v2.0.1](https://github.com/233255277/UU-Remote-LSP/releases/tag/v2.0.1) | 历史版本（versionCode 5） | 增加新界面提示队列 `f9.b` 的隐私文案过滤 |
| [v2.0.0](https://github.com/233255277/UU-Remote-LSP/releases/tag/v2.0.0) | 历史版本（versionCode 4） | 迁移到 libxposed API 102 + RemotePreferences |
| [v1.1.1](https://github.com/233255277/UU-Remote-LSP/releases/tag/v1.1.1) | Legacy（versionCode 3） | Xposed API 82 + New XSharedPreferences；已被 v2.x 取代 |

更早的 v1.0.x 版本本地没有保留源码或 APK，因此无法恢复。v2.0.0–v2.0.2 的源码保存在对应 Git tag 中，历史 APK 在对应 Release 附件里；新增版本以默认分支最新提交为准。校验和见 [CHANGELOG.md](CHANGELOG.md)。

## 功能（1 个总开关 + 7 个独立开关 + 1 个鼠标模式选择）

- **全键盘电脑键盘**：将远控「电脑键盘」页的紧凑键盘替换为全键盘（Esc/F1–F12、符号、导航、方向、数字小键盘，保留组合键模式）。
- **默认启用安全中转连接**：按会话读取 UU 的线路统计（`StatsInfo.isLanConnection()`），局域网直连不自动开启；线路未知时等待，确认非局域网后最多自动开启一次。手动选择优先，不按 Wi-Fi 或 IP 地址猜测。
- **屏蔽提示**（各自独立开关）：
  - 被控端 UU远程 更新提示：气泡、倒计时、版本过低弹窗；
  - 被控端显卡驱动版本过低提示；
  - 隐私防护提示：隐私安全状态条、被控端防窥模式未设置的提醒、隐私防护引导弹窗；
  - 网络不良 / 更换网络提示（3 类 lagging 提示）。
- **只屏蔽 UU远程 自身强制更新**：仅拦截 FORCE 类型（只有“关闭应用”的强制弹窗）；普通“新版本更新”提示保留，可正常选择“暂不更新”。
- 设置页使用 libxposed RemotePreferences，改动通过框架服务写入，Hook 侧读取；修改开关后需重启 UU远程 进程生效。

v2.0.2 的隐私相关改动：在旧界面 `H9.U.e()` 与新界面 `f9.J.e()` 两个隐私提醒 Presenter 入口跳过触发，并保留旧提示条 `com.remote.app.ui.view.c` 与 `f9.b` 的文案兜底。隐私提示的端到端复测状态见下方“验证与已知限制”。

## 全键盘长按（v2.1.1）

进入「电脑键盘」后，在键盘顶部切换「长按连发」。每次新建键盘视图时默认开启。

- **连续输入**：轻点仍只输入一次。普通键按住 400 毫秒后开始连发，目标间隔 60 毫秒。支持字母、数字、符号、方向、退格、删除、小键盘等，多指独立计时。
- **持续按住**：游戏中需要一直按住 W、方向键等时，关闭「长按连发」，从按下到抬手只发一对事件。
- **组合键**：Shift 可配合字母连续输入；Ctrl、Alt、Win 快捷键以及修饰键、锁定键、F1–F12、Esc、插入、菜单、截屏和暂停键不连发。
- **释放保护**：明显滑出、切页、失焦或取消触摸会停止对应连发并释放按键。切换侧栏只释放被隐藏的侧栏键。

## 桌面鼠标模式（v2.1.0）

在模块设置页选择模式，彻底退出 UU 远程并重新打开，再建立普通电脑桌面会话。触屏使用时在 UU 内选「鼠标指针」。屏幕触控和鼠标指针是输入方式，不代表光标在哪端绘制。

- **跟随 UU 远程**：默认，不安装鼠标相关回调。安卓 4.53.1 未保存 `smart_mouse` 时默认为真，还需被控端支持。普通桌面控制默认不将光标采集入视频，关闭智能开关不等于使用被控端鼠标。
- **本地鼠标**：不采集被控端光标；保留安卓本地指针，关闭当前会话的智能相对位移分支。
- **远程鼠标**：请求被控端将光标采集进视频，隐藏本地指针，借助原生相对位移分支发送移动。显示延迟会随网络变化。
- **智能鼠标**：启用原生自适应逻辑，普通桌面使用本地光标，部分隐藏指针的场景改发相对位移。

仅适配普通桌面控制，不改只观看、投屏等模式的捕获选项。远程、智能需要被控端支持智能鼠标，否则沿用 UU 行为。不覆盖 UU 自己保存的智能开关。如遇指针异常，改回「跟随 UU 远程」并重启 UU。

## 环境要求

- Android 9+（minSdk 26），Target SDK 35；原功能适配 UU远程 4.52.0，桌面鼠标模式按 4.53.1 适配。
- LSPosed **2.2+**，框架支持 **libxposed API 102**（当前版本不兼容旧版 libxposed API 82 / LSPosed 1.9.x）。
- 模块作用域：仅 `com.netease.uuremote`（`staticScope=true`）。
- v1.1.1 是旧版 legacy 实现，使用 Xposed API 82 + New XSharedPreferences；新框架已弃用/移除该接口，建议使用 v2.x。

## 安装

1. 从 [Releases](https://github.com/233255277/UU-Remote-LSP/releases) 下载 APK 并安装。
2. 在 LSPosed 管理器中启用「UU远程 LSP 增强」，作用域选择 UU远程。
3. 重启 UU远程 进程（无需重启手机）。打开 UU远程 远控界面；模块 App 的开关页可调整各功能。
4. 修改功能开关后重启 UU远程 进程才会重新读取配置。

Release APK 使用维护者的私有签名密钥；仓库不包含该密钥。自行从源码构建的 APK 使用你自己的密钥，签名不同，不能直接覆盖安装 Release 版（需先卸载）。

## 配置 key

| key | 默认 | 作用 |
|---|---|---|
| `enabled` | `true` | 总开关 |
| `full_keyboard` | `true` | 全键盘替换 |
| `safe_relay` | `true` | 仅非局域网新会话默认安全中转 |
| `desktop_mouse` | `follow` | 跟随原生 / `local` 本地 / `remote` 远程 / `smart` 智能 |
| `hide_peer_update` | `true` | 屏蔽被控端 UU远程 更新提示 |
| `hide_gpu_driver` | `true` | 屏蔽被控端显卡驱动提示 |
| `hide_privacy` | `true` | 屏蔽隐私防护提示 |
| `hide_network_hint` | `true` | 屏蔽网络不良/换网提示 |
| `hide_self_force_update` | `true` | 只屏蔽 UU远程 自身强制更新 |

## 构建

要求 JDK 17、Android SDK（platform 35、build-tools 35.0.0）和 Gradle wrapper（仓库已包含）。`scripts/bootstrap.sh` 可准备 SDK、libxposed 102 依赖和 ARM64 aapt2，默认路径按开发环境设置，可用环境变量覆盖。

```bash
# 1) 准备签名配置（仓库不包含 keystore）
cp keystore.properties.example keystore.properties
# 按示例文件注释生成 keystore/release.jks，并填写 storePassword/keyPassword

# 2) 可选：准备 SDK 和依赖（仓库已包含 wrapper 与 libxposed jars）
bash scripts/bootstrap.sh

# 3) 构建 release
./build.sh
# 产物: app/build/outputs/apk/release/app-release.apk

# 4) 校验签名、元数据、libxposed 类定义
bash scripts/verify-apk.sh
```

- `keystore.properties`、`keystore/`、`local.properties` 已被 `.gitignore` 忽略，切勿提交。
- ARM64 主机上 Android SDK 自带的 x86_64 aapt2 不可执行；脚本使用静态 aarch64 aapt2，路径见 `gradle.properties` 的 `android.aapt2FromMavenOverride`（可用环境变量调整）。
- 如果使用自己的 Android Studio/Gradle 工程，可绕过 `bootstrap.sh`，只需提供 SDK 和签名配置。

## 源码结构

```
app/src/main/java/com/dsh/uuremote/lsp/
  ModuleMain.java            libxposed API 102 入口
  XposedRuntime.java         hook(executable).intercept(chain) 适配层 / 日志
  HookCallback.java, HookParam.java   before/after 和参数封装
  HookInstaller.java         安装各 Hook
  KeyboardHooks.java         全键盘 View 替换、按键发送、离开页面清理
  RelayHooks.java            按会话统计判断线路，非局域网默认安全中转
  MouseHooks.java            桌面鼠标策略、被控端光标采集与本地指针显示
  PromptHooks.java           更新/显卡/网络/隐私提示与自身更新屏蔽
  SelfUpdateHooks.java       只屏蔽 FORCE 自身更新
  FullKeyboardView.java      纯 Android 全键盘 View
  TargetPrefs.java           Hook 侧 RemotePreferences 读取（2s 缓存）
  RemotePrefsClient.java     App 侧 XposedService 远程配置客户端
  SettingsActivity.java      开关设置页
  ModuleInfo.java, ModulePrefs.java, ModuleLog.java, HookUtil.java
app/src/main/resources/META-INF/xposed/
  java_init.list, module.prop, scope.list
app/libs/                    libxposed API/service/interface 102 jars
scripts/                     bootstrap.sh, verify-apk.sh
keystore.properties.example  本地签名示例
```

## 验证与已知限制

- v2.1.1 在 MuMu 安卓 15 上使用实际 FullKeyboardView 和模拟触摸事件完成 50 项断言，核对 4.53.0 编码及发送接口。未连接真实电脑验证远端键盘输入。

- v2.0.0 的核心功能（全键盘、默认安全中转、被控端更新提示、隐私状态条、隐私防护弹窗等）做过一次 UU远程 4.52.0 真机回归；全键盘切页清理在迭代中修复；测试设备身份不公开。
- 自身强制更新的 Hook 在 4.52.0 已安装并做过静态核对，但测试期间没有现场触发强制更新弹窗，因此“强制弹窗被拦、普通提示保留”仍需按版本复核。
- v2.0.1 / v2.0.2 的隐私提示改动已通过构建与 Hook 安装日志验证；最终版隐私提示的端到端 UI 复测状态以 Release 说明为准。
- v2.0.3 的中转回调已静态核对 UU远程 4.53.1，未核验版本若找不到统计回调则不自动切换。其他功能仍依赖 UU远程 4.52.0 的混淆类名/字段；UU远程 升级后需要重新核对。
- 鼠标模式按网易安卓 4.53.1（453001）核对，新旧界面已在 MuMu 用模拟状态和方法回调测试；尚未连接真实电脑核验光标绘制、游戏和外接鼠标。其他版本混淆名可能不同，找不到预期接口时保留原生行为。
- 不包含/不修改 UU远程 本体，也不会绕过服务端版本限制。

## 致谢

- [libxposed/api](https://github.com/libxposed/api)、[libxposed/service](https://github.com/libxposed/service)（API 102、RemotePreferences、XposedProvider）
- [LSPosed](https://github.com/LSPosed/LSPosed)
- [IDMask-libxposed102](https://github.com/wendaoliu048-ops/IDMask-libxposed102)（legacy → modern Hook 适配思路参考）
- [chxcodepro/uu-enhance-android](https://github.com/chxcodepro/uu-enhance-android)（Gradle wrapper 与早期构建环境参考）
- [lzhiyong/android-sdk-tools](https://github.com/lzhiyong/android-sdk-tools)（静态 aarch64 aapt2）

第三方依赖（libxposed jars、Gradle wrapper、旧版 Xposed API jar）保留各自的上游许可；本项目原创代码采用 MIT 许可证，详见 [LICENSE](LICENSE) 和 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
