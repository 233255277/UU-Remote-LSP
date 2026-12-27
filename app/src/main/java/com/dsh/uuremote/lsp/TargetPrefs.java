package com.dsh.uuremote.lsp;

import android.content.SharedPreferences;
import android.os.SystemClock;

import java.util.Map;

/**
 * 目标进程（UU远程）里读取模块配置。
 *
 * 配置来源：libxposed API 102 的 {@code XposedInterface.getRemotePreferences(group)}（只读），
 * 模块 App 侧通过 {@code XposedService.getRemotePreferences(group)} 写入，框架负责同步。
 * 不再使用 LSPosed legacy 的 New XSharedPreferences / 世界可读文件 / 自建 ContentProvider。
 */
final class TargetPrefs {

    private static final long CACHE_TTL_MS = 2000L;

    private static volatile ModulePrefs.Snapshot sCached;
    private static volatile long sCachedAt;
    private static volatile boolean sWarnedNotReadable;

    private TargetPrefs() {
    }

    static ModulePrefs.Snapshot load() {
        try {
            SharedPreferences prefs = XposedRuntime.remotePreferences(ModuleInfo.PREFS_NAME);
            Map<String, ?> all = prefs.getAll();
            ModulePrefs.Snapshot snapshot = ModulePrefs.Snapshot.of(all);
            cache(snapshot);
            return snapshot;
        } catch (Throwable error) {
            if (!sWarnedNotReadable) {
                sWarnedNotReadable = true;
                ModuleLog.w("远程配置暂不可读（libxposed RemotePreferences 不可用或框架不支持）："
                        + error);
            }
            cache(ModulePrefs.Snapshot.EMPTY);
            return ModulePrefs.Snapshot.EMPTY;
        }
    }

    /** 热点路径用：2 秒内复用上一次快照，避免频繁跨进程读配置。 */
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
}
