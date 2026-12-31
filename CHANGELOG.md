# 版本历史 / Changelog

只列出本地保留并确认过的版本；更早的 v1.0.x 没有留存源码或 APK。

## v2.1.1 — 2026-12-31（versionCode 9）

- 全键盘：新增可切换的长按连发；轻点输入一次，普通键按住 400ms 后以 60ms 目标间隔发送；关闭连发时可持续按住。
- 多指与释放：独立计时；滑出、切页、失焦、取消触摸和隐藏视图时释放；Shift 可配合连发，Ctrl/Alt/Win 快捷键与锁定键不连发。
- 本地调试签名 APK：`uu-lsp-v2.1.1-debug.apk`，SHA-256 `918d491848b770c54a9467a4adb7ad20e179a6e56786eff750fbf554a677b0c2`。
- 验证：MuMu 安卓 15 真实键盘视图与模拟触摸完成 50 项断言；未连接真实电脑做端到端验证。

## v2.1.0 — 2026-12-31（versionCode 8）

- 桌面鼠标模式：模块设置新增跟随 UU（默认）、本地、远程、智能四种选择，联动远端光标采集、本地指针显示和位移策略。
- 适配范围：普通电脑桌面会话，按 UU Android 4.53.1 核对；只观看、投屏及其他版本不强制修改。
- 验证：MuMu 独立回调测试 53 项通过；本地调试签名，未连接真实电脑验证光标绘制。

## v2.0.3 — 2026-12-31（versionCode 7）

- 安全中转：按会话读取线路统计，局域网直连不自动开启；未知线路等待，外网会话最多自动开启一次，手动选择优先。
- 验证：MuMu 独立回调测试 15 项通过；本地调试签名，未替换模拟器内的旧版模块。

## v2.0.2 — 2026-12-27（versionCode 6）

- 隐私提示：在旧界面 `H9.U.e()` 与新界面 `f9.J.e()` 两个 Presenter 入口跳过“被控端防窥模式未设置”等提醒；保留 `f9.b` 新提示队列与旧 `com.remote.app.ui.view.c` 提示条的文案过滤。
- APK：`uu-lsp-v2.0.2.apk`
- SHA-256：`4f5503a462968e972b303806c4f94056bab186fe6872a50b1c3d260ba486a892`
- 验证：构建/签名/类定义校验通过；Hook 安装日志已确认。隐私提示的端到端 UI 复测待按实际环境确认（发布说明为准）。
- 备注：PC 风格本地/远程/智能鼠标三模式尚未实现。

## v2.0.1 — 2026-12-27（versionCode 5）

- 隐私提示：新增新界面提示队列 `f9.b.b` 的隐私文案过滤（“被控端防窥模式未设置”/“不再提示”样式）；旧界面提示条过滤保留。
- APK：`uu-lsp-v2.0.1.apk`
- SHA-256：`75713b1a4bd3e65319f985a401aaedfb3124543af81dc5b5aeda9704620a9d00`

## v2.0.0 — 2026-12-27（versionCode 4）

- 从 legacy Xposed API 82 / New XSharedPreferences 迁移到 **libxposed API 102**。
- 配置改为 libxposed RemotePreferences（`uu_lsp_prefs`）；设置页通过 `XposedProvider`/`XposedService` 读写；Hook 侧通过 `XposedInterface.getRemotePreferences` 读取。
- 移除 legacy 入口、旧 `xposed_init`、PrefsProvider、XSharedPreferences 路径和旧依赖。
- 功能：全键盘、默认安全中转、被控端更新/显卡驱动/网络/隐私提示屏蔽、只屏蔽自身强制更新（普通更新提示保留）。
- 真机 4.52.0 回归做过核心功能验证；自身强制更新未现场触发，仍以静态核对/后续复测为准。
- APK：`uu-lsp-v2.0.0.apk`
- SHA-256：`5d9567637fc21f3f5d24f9a8ab06ea39651d8e3632c6a7dc6c560b394f3e890d`

## v1.1.1 — 2026-12-27（versionCode 3，Legacy）

- Xposed API 82 + LSPosed New XSharedPreferences；现已被 v2.x 取代。
- 功能：全键盘电脑键盘（切换页面时复位组合键）、默认安全中转、被控端更新/显卡驱动/网络/隐私提示屏蔽、只屏蔽自身强制更新。
- APK：`uu-lsp-v1.1.1-legacy.apk`（**根据保留的 v1.1.1 源码重建**；原始 APK 未留存）。
- SHA-256：`8b3ec4811cfa24704ad6478857c1ad609dcd5558a45f584ced21cdf1c1567f48`
- 注意：该版本不适用于移除 New XSharedPreferences 的新框架；请改用 v2.x。

## APK 签名与校验

- Release APK 使用维护者私有签名密钥；仓库不包含该密钥。
- 请按 Release 页面和本文件的 SHA-256 校验下载的 APK。
