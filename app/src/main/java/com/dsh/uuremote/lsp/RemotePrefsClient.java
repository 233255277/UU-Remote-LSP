package com.dsh.uuremote.lsp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 模块 App 侧的 libxposed 远程配置客户端（替代 New XSharedPreferences）。
 *
 * 模块 App 在 manifest 中声明 io.github.libxposed.service.XposedProvider；框架通过它把
 * IXposedService binder 送进本进程，再经 XposedServiceHelper 回调到这里。绑定成功后：
 *   - 设置页用 service.getRemotePreferences("uu_lsp_prefs") 读写；
 *   - Hook 进程用 XposedInterface.getRemotePreferences("uu_lsp_prefs") 读取同一配置。
 */
final class RemotePrefsClient {

    private static volatile XposedService sService;
    private static volatile boolean sRegistered;
    private static volatile String sLastError;
    private static volatile boolean sCapabilityMissing;
    private static final List<Runnable> sListeners = new ArrayList<>();
    private static final Handler sMain = new Handler(Looper.getMainLooper());

    private RemotePrefsClient() {
    }

    /** 每个模块 App 进程只注册一次服务监听；Provider 已缓存的 binder 会在注册时立即回调。 */
    static void register(Context context) {
        if (sRegistered) {
            return;
        }
        synchronized (RemotePrefsClient.class) {
            if (sRegistered) {
                return;
            }
            sRegistered = true;
        }
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(XposedService service) {
                    if (service == null) {
                        return;
                    }
                    try {
                        if ((service.getFrameworkProperties() & XposedService.PROP_CAP_REMOTE) == 0) {
                            sCapabilityMissing = true;
                            sService = null;
                            sLastError = "当前 LSPosed 框架不支持 libxposed 远程配置（缺少 remote 能力）";
                            ModuleLog.w("远程配置绑定失败: " + sLastError);
                            notifyListeners();
                            return;
                        }
                        // 立即验证远程配置组可打开；失败则视为未连接。
                        service.getRemotePreferences(ModuleInfo.PREFS_NAME);
                        sService = service;
                        sCapabilityMissing = false;
                        sLastError = null;
                        ModuleLog.i("libxposed 远程配置服务已连接: " + service.getFrameworkName()
                                + " " + service.getFrameworkVersion());
                    } catch (Throwable error) {
                        sService = null;
                        sLastError = String.valueOf(error);
                        ModuleLog.e("libxposed 远程配置服务不可用", error);
                    }
                    notifyListeners();
                }

                @Override
                public void onServiceDied(XposedService service) {
                    if (sService == service) {
                        sService = null;
                        notifyListeners();
                    }
                }
            });
        } catch (Throwable error) {
            sLastError = String.valueOf(error);
            ModuleLog.e("注册 libxposed 服务监听失败", error);
            notifyListeners();
        }
    }

    static boolean isConnected() {
        return sService != null;
    }

    /** 服务不可用时的说明；已连接返回 null。 */
    static String statusMessage() {
        if (sService != null) {
            return null;
        }
        if (sCapabilityMissing) {
            return "当前 LSPosed 框架不支持 libxposed 远程配置（需要支持 API 102 remote 能力的 LSPosed 2.2+）。";
        }
        if (sLastError != null && !sLastError.isEmpty()) {
            return "无法连接 LSPosed 远程配置服务：" + sLastError
                    + "\n请确认本模块已在 LSPosed 中启用，并重新打开本 App。";
        }
        return "正在连接 LSPosed 远程配置服务…\n若一直停在这里，请确认本模块已在 LSPosed 中启用，并重新打开本 App。";
    }

    static SharedPreferences remote() {
        XposedService service = sService;
        if (service == null) {
            return null;
        }
        try {
            return service.getRemotePreferences(ModuleInfo.PREFS_NAME);
        } catch (Throwable error) {
            sLastError = String.valueOf(error);
            ModuleLog.e("读取远程配置失败", error);
            return null;
        }
    }

    static boolean getBoolean(String key, boolean defaultValue) {
        SharedPreferences prefs = remote();
        if (prefs == null) {
            return defaultValue;
        }
        try {
            return prefs.getBoolean(key, defaultValue);
        } catch (Throwable error) {
            sLastError = String.valueOf(error);
            return defaultValue;
        }
    }

    static String mouseMode() {
        SharedPreferences prefs = remote();
        try {
            return prefs == null ? "follow" : prefs.getString(ModuleInfo.KEY_MOUSE, "follow");
        } catch (RuntimeException error) {
            ModuleLog.e("读取鼠标模式失败", error);
            return "follow";
        }
    }

    static boolean putMouseMode(String value) {
        return commit(ModuleInfo.KEY_MOUSE, value);
    }

    /** 写入远程配置；commit 同步等待框架处理，返回是否成功。 */
    static boolean putBoolean(String key, boolean value) {
        return commit(key, value);
    }

    private static boolean commit(String key, Object value) {
        SharedPreferences prefs = remote();
        if (prefs == null) {
            return false;
        }
        try {
            SharedPreferences.Editor editor = prefs.edit();
            if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else editor.putString(key, (String) value);
            boolean ok = editor.commit();
            if (ok) {
                sLastError = null;
            } else {
                sLastError = "commit 返回 false";
            }
            return ok;
        } catch (Throwable error) {
            sLastError = String.valueOf(error);
            ModuleLog.e("保存远程配置失败: " + key, error);
            return false;
        }
    }

    static void addListener(Runnable listener) {
        if (listener == null) {
            return;
        }
        synchronized (RemotePrefsClient.class) {
            sListeners.add(listener);
        }
        // 服务可能已在 onCreate 里同步绑好；异步通知，避免在 UI 尚未构建完时刷新
        sMain.post(listener);
    }

    static void removeListener(Runnable listener) {
        if (listener == null) {
            return;
        }
        synchronized (RemotePrefsClient.class) {
            sListeners.remove(listener);
        }
    }

    private static void notifyListeners() {
        final List<Runnable> copy;
        synchronized (RemotePrefsClient.class) {
            copy = new ArrayList<>(sListeners);
        }
        for (final Runnable listener : copy) {
            sMain.post(listener);
        }
    }
}
