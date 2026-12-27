package com.dsh.uuremote.lsp;

import android.content.Context;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.util.Map;

import de.robv.android.xposed.XSharedPreferences;

/**
 * 目标进程（UU远程）里读取模块配置。
 *
 * 读取链路：
 *  1) LSPosed New XSharedPreferences（manifest 已声明 xposedsharedprefs=true、xposedminversion=93；
 *     模块 App 用 MODE_WORLD_READABLE 写配置）；
 *  2) 读不到时退回模块 App 的只读 ContentProvider（兼容 New XSharedPreferences 被限制/后续移除）。
 *
 * 本类只在 legacy 源集编译，模块 App 进程不会加载它（那里没有 Xposed 运行时）。
 * Hook 里优先用 {@link #cached()}；配置刚在设置页改完、需要立刻生效时用 {@link #load()}。
 */
final class TargetPrefs {

    private static final long CACHE_TTL_MS = 2000L;

    private static volatile ModulePrefs.Snapshot sCached;
    private static volatile long sCachedAt;
    private static volatile boolean sWarnedNotReadable;

    private TargetPrefs() {
    }

    /** 强制重新读取（每次都 reload XSharedPreferences / 查询 Provider）。 */
    static ModulePrefs.Snapshot load() {
        ModulePrefs.Snapshot snapshot = readXSharedPreferences();
        if (!snapshot.isEmpty()) {
            cache(snapshot);
            return snapshot;
        }
        Context context = currentApplication();
        ModulePrefs.Snapshot fallback = ModulePrefs.loadViaProvider(context);
        if (!fallback.isEmpty()) {
            cache(fallback);
            return fallback;
        }
        cache(snapshot);
        return snapshot;
    }

    /** 热点路径用：2 秒内复用上一次快照，避免频繁读文件/跨进程查询。 */
    static ModulePrefs.Snapshot cached() {
        ModulePrefs.Snapshot snapshot = sCached;
        long now = SystemClock.elapsedRealtime();
        if (snapshot != null && now - sCachedAt < CACHE_TTL_MS) {
            return snapshot;
        }
        return load();
    }

    static void invalidate() {
        sCached = null;
        sCachedAt = 0L;
    }

    private static void cache(ModulePrefs.Snapshot snapshot) {
        sCached = snapshot;
        sCachedAt = SystemClock.elapsedRealtime();
    }

    private static ModulePrefs.Snapshot readXSharedPreferences() {
        try {
            XSharedPreferences prefs = new XSharedPreferences(ModuleInfo.MODULE_PACKAGE, ModuleInfo.PREFS_NAME);
            // New XSharedPreferences 的推荐检查：文件不存在/不可读时直接走默认值与 Provider 兜底。
            if (prefs.getFile() == null || !prefs.getFile().canRead()) {
                if (!sWarnedNotReadable) {
                    sWarnedNotReadable = true;
                    ModuleLog.w("模块配置暂不可读（模块设置页尚未保存/New XSharedPreferences 未生效）");
                }
                return ModulePrefs.Snapshot.EMPTY;
            }
            prefs.reload();
            Map<String, ?> all = prefs.getAll();
            return ModulePrefs.Snapshot.of(all);
        } catch (Throwable error) {
            // XSharedPreferences 在本进程不可用（非 LSPosed 环境等）时静默失败，交给 Provider 兜底
            return ModulePrefs.Snapshot.EMPTY;
        }
    }

    private static Context currentApplication() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method currentApplication = activityThread.getMethod("currentApplication");
            Object application = currentApplication.invoke(null);
            return application instanceof Context ? (Context) application : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
