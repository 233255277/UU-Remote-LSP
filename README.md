# UU远程 LSP 增强 v2.0.0（历史版本）

这是 v2.0.0 的历史源码（versionCode 4），当前主线为 **v2.0.2**，请优先使用最新版本。

- 首个 **libxposed API 102** 版本：移除 legacy Xposed API 82、New XSharedPreferences、旧配置 Provider。
- 配置改用 libxposed RemotePreferences（组 `uu_lsp_prefs`）。
- 功能：全键盘、默认安全中转、被控端更新/显卡驱动/网络/隐私提示屏蔽、只屏蔽自身强制更新。
- 适配 UU远程 4.52.0；要求 LSPosed 2.2+ / libxposed API 102。

安装、配置、构建与已知限制见最新版 README 与 Release。本版本不包含签名密钥。

- 当前仓库：<https://github.com/233255277/UU-Remote-LSP>
- Release：<https://github.com/233255277/UU-Remote-LSP/releases/tag/v2.0.0>
