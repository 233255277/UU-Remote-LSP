package com.dsh.uuremote.lsp;

import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * “使用安全中转连接”默认开启。
 *
 * 4.52.0 时序（安全中转状态默认 false，每会话重置）：
 *   - 旧界面：X9.Z.S0(PeerConnectionState) 写入 peer 状态；随后 p280t9.C2572t 观察到
 *     kPeerConnected，若 X9.Z.f15516l2 为 true 才调用 X9.Z.J0(true)。
 *   - 新 Compose 界面：g9.b0 的 W(boolean) 同样由 peer 回调按状态重放。
 *
 * 这里不提前调用 J0（房间 handle 可能还没好），而是在 peer 连接成功后主动调一次
 * J0(true)/W(true)，并用 touched 标记避免覆盖用户在本会话里手动关掉的选择。
 * 每个 presenter 实例只自动开启一次；状态由 App 自己持久在内存中供重连重放。
 */
final class RelayHooks {

    /** 旧界面 presenter 候选（4.52 / 4.53）。 */
    private static final String[] LEGACY_PRESENTERS = {"X9.Z", "Z9.Z"};

    /** 新 Compose 界面 presenter 候选：类名 + relay 状态字段。 */
    private static final String[][] MODERN_PRESENTERS = {
            {"g9.b0", "B1"},
            {"h9.Y", "B1"},
    };

    private static final ThreadLocal<Boolean> AUTO = new ThreadLocal<>();
    private static final WeakHashMap<Object, SessionState> SESSIONS = new WeakHashMap<>();

    private RelayHooks() {
    }

    static void install(ClassLoader classLoader) {
        int legacy = 0;
        for (String className : LEGACY_PRESENTERS) {
            Class<?> presenter = HookUtil.findClass(classLoader, className);
            if (presenter == null) {
                continue;
            }
            if (installLegacy(classLoader, presenter)) {
                legacy++;
            }
        }
        if (legacy == 0) {
            ModuleLog.w("未找到旧界面安全中转 presenter（X9.Z/Z9.Z），默认中转可能不生效");
        }

        int modern = 0;
        for (String[] entry : MODERN_PRESENTERS) {
            Class<?> presenter = HookUtil.findClass(classLoader, entry[0]);
            if (presenter == null) {
                continue;
            }
            try {
                // 新 Compose 界面：App 自己会在 peer 回调里重放 W(true)。把初始状态置 true 即可等价默认开启，
                // 用户之后手动关掉会写回 false，不影响本会话；新会话重新构造时再次默认 true。
                XposedBridge.hookAllConstructors(presenter, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (!HookUtil.feature(ModuleInfo.KEY_SAFE_RELAY)) {
                                return;
                            }
                            Object state = HookUtil.getFieldValue(param.thisObject, entry[1]);
                            if (HookUtil.setStateBooleanTrue(state)) {
                                ModuleLog.i("安全中转默认开启（新界面）: " + entry[0]);
                            } else {
                                ModuleLog.w("安全中转默认开启失败（新界面）: " + entry[0]);
                            }
                        } catch (Throwable error) {
                            ModuleLog.e("新界面安全中转 Hook 异常", error);
                        }
                    }
                });
                modern++;
                ModuleLog.i("已挂钩新界面安全中转 presenter: " + entry[0]);
            } catch (Throwable error) {
                ModuleLog.e("挂钩新界面安全中转失败: " + entry[0], error);
            }
        }
        if (modern == 0) {
            ModuleLog.w("未找到新界面安全中转 presenter（可能未启用新 Compose 远控界面）");
        }
    }

    private static boolean installLegacy(ClassLoader classLoader, Class<?> presenter) {
        try {
            final Method setter = findRelaySetter(presenter);
            final Method peerState = findPeerStateMethod(presenter);
            if (setter == null || peerState == null) {
                ModuleLog.w("旧界面 presenter 结构不匹配，跳过: " + presenter.getName()
                        + " setter=" + setter + " peerState=" + peerState);
                return false;
            }

            // 记录任何非模块触发的 J0(true/false)：用户手动开关或 App 自己的重放。
            XposedBridge.hookMethod(setter, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (AUTO.get() != null) {
                            return;
                        }
                        session(param.thisObject).touched = true;
                    } catch (Throwable error) {
                        ModuleLog.e("安全中转 touched Hook 异常", error);
                    }
                }
            });

            // peer 状态变化：连接成功时按需补一次 J0(true)。
            XposedBridge.hookMethod(peerState, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null || param.args.length == 0) {
                            return;
                        }
                        if (!"kPeerConnected".equals(HookUtil.enumName(param.args[0]))) {
                            return;
                        }
                        if (!HookUtil.feature(ModuleInfo.KEY_SAFE_RELAY)) {
                            return;
                        }
                        final Object vm = param.thisObject;
                        final SessionState state = session(vm);
                        synchronized (state) {
                            if (state.touched || state.autoTried) {
                                return;
                            }
                            state.autoTried = true;
                        }
                        final Handler main = new Handler(Looper.getMainLooper());
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!HookUtil.feature(ModuleInfo.KEY_SAFE_RELAY)) {
                                    synchronized (state) {
                                        // 用户此时改为关闭：本次不自动开启，但不影响后续手动操作
                                        state.autoTried = false;
                                    }
                                    return;
                                }
                                AUTO.set(Boolean.TRUE);
                                try {
                                    Object result = setter.invoke(vm, Boolean.TRUE);
                                    ModuleLog.i("安全中转已默认开启: " + presenter.getName()
                                            + ".J0(true) -> " + result);
                                } catch (Throwable error) {
                                    ModuleLog.e("安全中转自动开启失败", error);
                                } finally {
                                    AUTO.remove();
                                }
                            }
                        });
                    } catch (Throwable error) {
                        ModuleLog.e("安全中转 peer 状态 Hook 异常", error);
                    }
                }
            });
            ModuleLog.i("已挂钩旧界面安全中转: " + presenter.getName()
                    + "#" + peerState.getName() + " + " + setter.getName());
            return true;
        } catch (Throwable error) {
            ModuleLog.e("挂钩旧界面安全中转失败: " + presenter.getName(), error);
            return false;
        }
    }

    private static SessionState session(Object presenter) {
        synchronized (SESSIONS) {
            SessionState state = SESSIONS.get(presenter);
            if (state == null) {
                state = new SessionState();
                SESSIONS.put(presenter, state);
            }
            return state;
        }
    }

    /** 找 (boolean)->boolean 的 relay setter；4.52/4.53 名为 J0，但不把方法名当唯一条件。 */
    private static Method findRelaySetter(Class<?> type) {
        Method byShape = null;
        for (Method method : type.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length != 1 || parameters[0] != boolean.class) {
                continue;
            }
            if (method.getReturnType() != boolean.class || Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            if ("J0".equals(method.getName())) {
                method.setAccessible(true);
                return method;
            }
            if (byShape == null) {
                byShape = method;
            }
        }
        if (byShape != null) {
            byShape.setAccessible(true);
        }
        return byShape;
    }

    /** 找接收 PeerConnectionState 的 S0 方法（按参数类型名，不依赖混淆包名/方法名）。 */
    private static Method findPeerStateMethod(Class<?> type) {
        for (Method method : type.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length != 1 || Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            String parameterName = parameters[0].getName();
            if (!parameterName.endsWith("PeerConnectionState")) {
                continue;
            }
            if (method.getReturnType() == void.class) {
                method.setAccessible(true);
                return method;
            }
        }
        return null;
    }

    private static final class SessionState {
        boolean touched;
        boolean autoTried;
    }
}
