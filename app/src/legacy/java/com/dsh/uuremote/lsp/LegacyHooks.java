package com.dsh.uuremote.lsp;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 传统 Xposed API 82+ 的业务 Hook 安装入口。
 *
 * 所有 Hook 在 UU远程 进程启动早期安装，具体功能开关在每次回调里读取，
 * 所以用户改设置后新开/重连就能生效，不必重启手机；Hooks 自身不依赖当前开关状态。
 * 这样模块总开关关闭时只是不产生任何界面/行为变化，重新开启也无需重启。
 */
final class LegacyHooks {

    private LegacyHooks() {
    }

    static void install(XC_LoadPackage.LoadPackageParam lpParam) {
        final ClassLoader classLoader = lpParam.classLoader;
        ModuleLog.i("legacy 入口已加载: package=" + lpParam.packageName
                + ", process=" + lpParam.processName
                + ", classLoader=" + classLoader
                + ", api=" + XposedBridge.getXposedVersion());

        ModulePrefs.Snapshot prefs = TargetPrefs.load();
        ModuleLog.i("当前配置: master=" + prefs.isEnabled()
                + ", keyboard=" + prefs.getBoolean(ModuleInfo.KEY_FULL_KEYBOARD, true)
                + ", relay=" + prefs.getBoolean(ModuleInfo.KEY_SAFE_RELAY, true)
                + ", hidePeerUpdate=" + prefs.getBoolean(ModuleInfo.KEY_HIDE_PEER_UPDATE, true)
                + ", hideGpuDriver=" + prefs.getBoolean(ModuleInfo.KEY_HIDE_GPU_DRIVER, true)
                + ", hidePrivacy=" + prefs.getBoolean(ModuleInfo.KEY_HIDE_PRIVACY, true)
                + ", hideNetwork=" + prefs.getBoolean(ModuleInfo.KEY_HIDE_NETWORK_HINT, true)
                + ", hideSelfForceUpdate=" + prefs.getBoolean(ModuleInfo.KEY_HIDE_SELF_FORCE_UPDATE, true));

        // 即使总开关当前关闭也安装 Hook：回调里会检查总开关并直接放行，
        // 这样用户在设置页重新开启后不用再杀进程/重启设备。
        safeRun("全键盘", new Runnable() {
            @Override
            public void run() {
                KeyboardHooks.install(classLoader);
            }
        });
        safeRun("安全中转", new Runnable() {
            @Override
            public void run() {
                RelayHooks.install(classLoader);
            }
        });
        safeRun("提示屏蔽", new Runnable() {
            @Override
            public void run() {
                PromptHooks.install(classLoader);
            }
        });
        safeRun("自身更新屏蔽", new Runnable() {
            @Override
            public void run() {
                SelfUpdateHooks.install(classLoader);
            }
        });
        ModuleLog.i("业务 Hook 安装流程结束");
    }

    private static void safeRun(String name, Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            ModuleLog.e("安装失败: " + name + "（已吞掉异常，UU远程 继续运行）", error);
        }
    }
}
