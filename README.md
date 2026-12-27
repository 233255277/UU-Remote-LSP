# UU远程 LSP 增强 v1.1.1（Legacy / 历史版本）

这是 **legacy** 源码（versionCode 3，Xposed API 82 + LSPosed New XSharedPreferences）。它已被 v2.x（libxposed API 102 + RemotePreferences）取代，**不要在新框架上使用**。

- 功能：全键盘电脑键盘、默认安全中转、被控端更新/显卡驱动/网络/隐私提示屏蔽、只屏蔽自身强制更新（普通更新提示保留）。
- 适配 UU远程 4.52.0；依赖 legacy Xposed 框架 API 和原 New XSharedPreferences 行为。
- 仅作历史留存；新安装请使用 [最新 Release](https://github.com/233255277/UU-Remote-LSP/releases/latest)。

本版本源码保留当时的 legacy 模块结构。构建需要旧的 Xposed API 82 jar（`app/libs/xposed-api-82.jar`）及单独的签名密钥；本仓库不包含签名密钥。

- 当前仓库：<https://github.com/233255277/UU-Remote-LSP>
- Release：<https://github.com/233255277/UU-Remote-LSP/releases/tag/v1.1.1>
