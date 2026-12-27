package com.dsh.uuremote.lsp;

import android.util.Log;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 传统 Xposed API 入口，类名必须与 assets/xposed_init 一致。
 * LSPosed 声明（xposedmodule / xposedminversion=93 / xposedsharedprefs / xposedscope）在
 * legacy 的 AndroidManifest.xml 里。
 *
 * 这里只做：作用域过滤 + 日志桥接（XposedBridge.log）+ 转交 {@link LegacyHooks}。
 * 业务 Hook 写在 LegacyHooks.java。
 */
public final class XposedEntry implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpParam) {
        if (lpParam == null || !ModuleInfo.TARGET_PACKAGE.equals(lpParam.packageName)) {
            return;
        }
        ModuleLog.attach(new ModuleLog.Sink() {
            @Override
            public void log(int priority, String message, Throwable error) {
                StringBuilder line = new StringBuilder();
                line.append('[').append(ModuleLog.TAG).append("] ").append(message);
                if (error != null) {
                    line.append('\n').append(Log.getStackTraceString(error));
                }
                XposedBridge.log(line.toString());
            }
        });
        try {
            LegacyHooks.install(lpParam);
        } catch (Throwable error) {
            // 模块初始化失败不能影响 UU远程 本身
            ModuleLog.e("模块初始化失败（已吞掉异常）", error);
        }
    }
}
