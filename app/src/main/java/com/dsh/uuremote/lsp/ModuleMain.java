package com.dsh.uuremote.lsp;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * libxposed API 102 模块入口（META-INF/xposed/java_init.list 指向本类）。
 *
 * 必须在 <code>META-INF/xposed/module.prop</code> 中声明 minApiVersion/targetApiVersion=102；
 * 旧的 assets/xposed_init 与 legacy Xposed 接口已全部移除。
 */
public final class ModuleMain extends XposedModule {

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        XposedRuntime.attach(this);
        ModuleLog.i("libxposed 入口已加载: process=" + param.getProcessName()
                + ", systemServer=" + param.isSystemServer()
                + ", api=" + getApiVersion()
                + ", framework=" + getFrameworkName() + " " + getFrameworkVersion());
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        XposedRuntime.attach(this);
        if (!ModuleInfo.TARGET_PACKAGE.equals(param.getPackageName())) {
            return;
        }
        ModuleLog.i("目标包就绪: " + param.getPackageName()
                + ", first=" + param.isFirstPackage()
                + ", pid=" + android.os.Process.myPid()
                + ", classLoader=" + param.getClassLoader());
        try {
            HookInstaller.install(param.getClassLoader());
        } catch (Throwable error) {
            // 模块初始化失败不能影响 UU远程 本身
            ModuleLog.e("模块初始化失败（已吞掉异常）", error);
        }
    }
}
