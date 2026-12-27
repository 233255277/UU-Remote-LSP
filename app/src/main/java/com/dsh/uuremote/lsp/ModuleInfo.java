package com.dsh.uuremote.lsp;

/** 模块的固定标识：包名、作用域、配置文件名与配置 key 常量。 */
public final class ModuleInfo {

    /** 模块自身包名（= applicationId = namespace）。 */
    public static final String MODULE_PACKAGE = "com.dsh.uuremote.lsp";

    /** 固定作用域：UU远程。 */
    public static final String TARGET_PACKAGE = "com.netease.uuremote";

    /** 模块 App 的 SharedPreferences 文件名（Hook 进程用同名读取）。 */
    public static final String PREFS_NAME = "uu_lsp_prefs";

    /** 只读配置 ContentProvider 的 authority（兜底读取用）。 */
    public static final String PREFS_AUTHORITY = "com.dsh.uuremote.lsp.prefs";

    /**
     * 配置 key：模块总开关（boolean，默认 true）。
     * 业务设置项的 key 建议也统一加在这里，供设置页与 Hook 共用，避免拼写不一致。
     */
    public static final String KEY_ENABLED = "enabled";

    // ---- 业务开关（全部默认 true：用户安装后即可获得所选功能，每个都能独立关掉） ----
    /** 电脑键盘显示为全键盘（图二布局），关闭后恢复原生紧凑键盘。 */
    public static final String KEY_FULL_KEYBOARD = "full_keyboard";
    /** 每个新远控会话默认开启“使用安全中转连接”。 */
    public static final String KEY_SAFE_RELAY = "safe_relay";
    /** 屏蔽“更新被控端 UU远程”相关提示/弹窗。 */
    public static final String KEY_HIDE_PEER_UPDATE = "hide_peer_update";
    /** 屏蔽“被控端显卡驱动版本过低，请升级驱动”提示。 */
    public static final String KEY_HIDE_GPU_DRIVER = "hide_gpu_driver";
    /** 屏蔽“隐私安全状态需关注”等隐私防护提示。 */
    public static final String KEY_HIDE_PRIVACY = "hide_privacy";
    /** 屏蔽“网络延迟高/请切换到更好的网络环境”等网络提示。 */
    public static final String KEY_HIDE_NETWORK_HINT = "hide_network_hint";
    /** 只屏蔽 UU远程 自身的强制更新（只有“关闭应用”的强制更新）；普通更新提示保留。 */
    public static final String KEY_HIDE_SELF_FORCE_UPDATE = "hide_self_force_update";

    private ModuleInfo() {
    }
}
