package com.dsh.uuremote.lsp;

import android.content.SharedPreferences;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * libxposed API 102 运行时适配层：保存 {@link XposedInterface}、转发日志、读取远程配置、
 * 并把旧的 before/after 回调语义映射到 {@code hook(executable).intercept(chain -> ...)}。
 * 所有 Hook 代码不再引用 de.robv.android.xposed。
 */
final class XposedRuntime {

    private static volatile XposedInterface sApi;
    private static volatile boolean sSinkAttached;

    private XposedRuntime() {
    }

    static void attach(XposedInterface api) {
        if (api == null) {
            return;
        }
        sApi = api;
        if (!sSinkAttached) {
            sSinkAttached = true;
            ModuleLog.attach(new ModuleLog.Sink() {
                @Override
                public void log(int priority, String message, Throwable error) {
                    XposedInterface current = sApi;
                    if (current != null) {
                        try {
                            if (error == null) {
                                current.log(priority, ModuleLog.TAG, message);
                            } else {
                                current.log(priority, ModuleLog.TAG, message, error);
                            }
                            return;
                        } catch (Throwable ignored) {
                            // 继续走 logcat 兜底
                        }
                    }
                    String line = error == null ? message
                            : message + "\n" + Log.getStackTraceString(error);
                    Log.println(priority, ModuleLog.TAG, line);
                }
            });
        }
    }

    static XposedInterface api() {
        XposedInterface api = sApi;
        if (api == null) {
            throw new IllegalStateException("XposedInterface 尚未注入");
        }
        return api;
    }

    static int apiVersion() {
        try {
            return api().getApiVersion();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static String frameworkName() {
        try {
            return api().getFrameworkName();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    static String frameworkVersion() {
        try {
            return api().getFrameworkVersion();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    /** libxposed 远程配置：Hook 侧只读，写入由模块 App 的 XposedService 完成。 */
    static SharedPreferences remotePreferences(String group) {
        return api().getRemotePreferences(group);
    }

    static void hookMethod(Executable executable, final HookCallback callback) {
        if (executable == null || callback == null) {
            throw new IllegalArgumentException("executable/callback == null");
        }
        try {
            executable.setAccessible(true);
        } catch (Throwable ignored) {
            // 部分框架方法不允许 setAccessible，交给 API 处理
        }
        api().hook(executable)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(new XposedInterface.Hooker() {
                    @Override
                    public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        return dispatch(chain, callback);
                    }
                });
    }

    static void hookAllMethods(Class<?> clazz, String methodName, HookCallback callback) {
        if (clazz == null) {
            return;
        }
        for (Method method : clazz.getDeclaredMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            try {
                hookMethod(method, callback);
            } catch (Throwable error) {
                ModuleLog.e("hookAllMethods 失败: " + clazz.getName() + "." + methodName, error);
            }
        }
    }

    static void hookAllConstructors(Class<?> clazz, HookCallback callback) {
        if (clazz == null) {
            return;
        }
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            try {
                hookMethod(constructor, callback);
            } catch (Throwable error) {
                ModuleLog.e("hookAllConstructors 失败: " + clazz.getName(), error);
            }
        }
    }

    private static Object dispatch(XposedInterface.Chain chain, HookCallback callback) throws Throwable {
        HookParam param = new HookParam(chain.getExecutable(), chain.getThisObject(),
                chain.getArgs().toArray());
        try {
            callback.beforeHookedMethod(param);
        } catch (Throwable error) {
            ModuleLog.e("before Hook 异常: " + param.method, error);
        }

        if (!param.hasResult() && !param.hasThrowable()) {
            try {
                Object result;
                if (chain.getArgs().isEmpty()) {
                    result = chain.proceed();
                } else {
                    result = chain.proceed(param.args);
                }
                param.setResultInternal(result);
            } catch (Throwable error) {
                param.setThrowableInternal(error);
            }
            if (param.thisObject == null) {
                Object self = chain.getThisObject();
                if (self != null) {
                    param.thisObject = self;
                }
            }
        }

        try {
            callback.afterHookedMethod(param);
        } catch (Throwable error) {
            ModuleLog.e("after Hook 异常: " + param.method, error);
        }

        if (param.hasResult()) {
            return param.getResult();
        }
        if (param.hasThrowable()) {
            throw param.getThrowable();
        }
        return null;
    }
}
