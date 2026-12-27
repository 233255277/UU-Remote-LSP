# UU远程 LSP 增强 v2.0.1（历史版本）

这是 v2.0.1 的历史源码（versionCode 5），当前主线为 **v2.0.2**，请优先使用最新版本。

- 架构：libxposed API 102 + RemotePreferences；适配 UU远程 4.52.0。
- 功能：全键盘、默认安全中转、被控端更新/显卡驱动/网络/隐私提示屏蔽、只屏蔽自身强制更新（普通更新提示保留）。
- 相对 v2.0.0 的改动：补上新界面提示队列（`f9.b`）的“被控端防窥模式未设置”隐私提示过滤；旧界面提示条过滤保留。
- 后续 v2.0.2 继续在隐私提醒 Presenter 入口（`f9.J.e` / `H9.U.e`）拦截。

安装、配置、构建与已知限制见最新版 README 与各版本 Release。本版本不包含签名密钥。

- 当前仓库：<https://github.com/233255277/UU-Remote-LSP>
- Release：<https://github.com/233255277/UU-Remote-LSP/releases/tag/v2.0.1>
