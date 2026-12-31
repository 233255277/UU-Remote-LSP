package com.dsh.uuremote.lsp;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.ref.WeakReference;


/**
 * 把“电脑键盘”页（ScreenCombinedFragment，原本是紧凑键盘 + 组合键）替换成图二风格的全键盘。
 *
 * 做法：
 *   - onCreateView after：开启开关时返回模块的 FullKeyboardView；
 *   - onViewCreated before：看到 FullKeyboardView 就跳过原 Compose 初始化（原方法会把 view 强转为 ComposeView）；
 *   - 按键事件：FullKeyboardView 回调 Android KeyEvent 键码 → ob.b.d(code, down)（4.52）
 *     生成 kbd_press/kbd_release JSON → ScreenKeyboardFragment.r().O0(rawEvent) 发送；
 *   - 离开电脑键盘页（切到输入法/快捷键或收起键盘）时，原 App 会抬起所有锁存修饰键并关闭
 *     组合键模式。由于 onViewCreated 被跳过，这个监听要由本类补上（hook ScreenKeyboardFragment.y）。
 */
final class KeyboardHooks {

    private static final String COMBINED_FRAGMENT =
            "com.remote.app.ui.fragment.screen.ScreenCombinedFragment";

    /** 最近创建的全键盘视图；y(mode) 切页清理直接用它，避免依赖 FragmentManager 内部结构。 */
    private static volatile WeakReference<FullKeyboardView> sLastKeyboardView;

    private KeyboardHooks() {
    }

    static void install(ClassLoader classLoader) {
        Class<?> fragmentClass = HookUtil.findClass(classLoader, COMBINED_FRAGMENT);
        if (fragmentClass == null) {
            ModuleLog.w("未找到电脑键盘 Fragment，跳过全键盘: " + COMBINED_FRAGMENT);
            return;
        }
        try {
            final Method onCreateView = findMethod(fragmentClass, "onCreateView",
                    LayoutInflater.class, ViewGroup.class, Bundle.class);
            final Method onViewCreated = findMethod(fragmentClass, "onViewCreated",
                    View.class, Bundle.class);
            if (onCreateView == null || onViewCreated == null) {
                ModuleLog.w("电脑键盘 Fragment 生命周期方法不匹配，跳过全键盘");
                return;
            }

            // 先装 onViewCreated 的跳过逻辑，保证 onCreateView 返回自定义视图后不会走到原来的 Compose 强转。
            XposedRuntime.hookMethod(onViewCreated, new HookCallback() {
                @Override
                protected void beforeHookedMethod(HookParam param) {
                    try {
                        if (param.args != null && param.args.length > 0
                                && param.args[0] instanceof FullKeyboardView) {
                            param.setResult(null);
                        }
                    } catch (Throwable error) {
                        ModuleLog.e("全键盘 onViewCreated Hook 异常", error);
                    }
                }
            });

            XposedRuntime.hookMethod(onCreateView, new HookCallback() {
                @Override
                protected void afterHookedMethod(HookParam param) {
                    try {
                        if (!HookUtil.feature(ModuleInfo.KEY_FULL_KEYBOARD)) {
                            return;
                        }
                        if (param.getResult() == null) {
                            return;
                        }
                        Context context = null;
                        if (param.args != null && param.args.length > 0
                                && param.args[0] instanceof LayoutInflater) {
                            context = ((LayoutInflater) param.args[0]).getContext();
                        }
                        if (context == null) {
                            return;
                        }
                        FullKeyboardView view = new FullKeyboardView(
                                context,
                                new TargetKeySender(param.thisObject, classLoader),
                                false);
                        sLastKeyboardView = new WeakReference<>(view);
                        param.setResult(view);
                        ModuleLog.i("电脑键盘已切换为全键盘视图");
                    } catch (Throwable error) {
                        ModuleLog.e("创建全键盘视图失败（保留原生键盘）", error);
                    }
                }
            });
            ModuleLog.i("已挂钩电脑键盘页: " + COMBINED_FRAGMENT);
            installModeSwitchCleanup(classLoader);
            installPauseCleanup(classLoader);
        } catch (Throwable error) {
            ModuleLog.e("挂钩电脑键盘页失败", error);
        }
    }

    /**
     * 补回原 Compose 页面里的键盘模式监听：从电脑键盘页（lb.b）切走时，对当前
     * ScreenCombinedFragment 的 FullKeyboardView 执行 releaseAllKeys + setComboMode(false)，
     * 防止切到相邻的“快捷键”页时锁存的 Ctrl/Shift 在远端一直按着。
     */
    private static void installModeSwitchCleanup(ClassLoader classLoader) {
        Class<?> host = HookUtil.findClass(classLoader,
                "com.remote.app.ui.fragment.screen.ScreenKeyboardFragment");
        if (host == null) {
            ModuleLog.w("未找到 ScreenKeyboardFragment，跳过切页释放 Hook");
            return;
        }
        Method modeSwitch = null;
        for (Method method : host.getDeclaredMethods()) {
            if ("y".equals(method.getName()) && method.getParameterTypes().length == 1) {
                modeSwitch = method;
                modeSwitch.setAccessible(true);
                break;
            }
        }
        if (modeSwitch == null) {
            ModuleLog.w("未找到 ScreenKeyboardFragment.y(mode)，跳过切页释放 Hook");
            return;
        }
        XposedRuntime.hookMethod(modeSwitch, new HookCallback() {
            @Override
            protected void afterHookedMethod(HookParam param) {
                try {
                    if (param.args == null || param.args.length == 0) {
                        return;
                    }
                    Object mode = param.args[0];
                    String modeClass = mode == null ? "" : mode.getClass().getName();
                    ModuleLog.i("键盘模式切换 -> " + modeClass);
                    // 4.52 实际类名 lb.b；4.53 可能为 nb.b。进入电脑键盘模式时不清理。
                    if ("lb.b".equals(modeClass) || "nb.b".equals(modeClass)) {
                        return;
                    }
                    // 即使此时关闭了模块，也必须释放本页已经发出的按键。
                    WeakReference<FullKeyboardView> reference = sLastKeyboardView;
                    FullKeyboardView keyboard = reference == null ? null : reference.get();
                    if (keyboard != null) {
                        keyboard.releaseAllKeys();
                        keyboard.setComboMode(false);
                        ModuleLog.i("离开电脑键盘页（y 模式切换），已释放全键盘按键并关闭组合键模式");
                    }
                } catch (Throwable error) {
                    ModuleLog.e("切页释放全键盘按键异常", error);
                }
            }
        });
        ModuleLog.i("已挂钩键盘模式切换: y(mode)（切走时释放锁存）");
    }

    /**
     * 备用清理路径：电脑键盘所在 Fragment 被 pause 时（切到相邻页、收起键盘等）释放所有按键并关闭
     * 组合键模式。用于兜底 y(mode) 未按预期触发或找不到子 Fragment 的情况。
     */
    private static void installPauseCleanup(ClassLoader classLoader) {
        Class<?> base = HookUtil.findClass(classLoader, "com.remote.provider.BaseFragment");
        if (base == null) {
            ModuleLog.w("未找到 BaseFragment，跳过电脑键盘 onPause 清理");
            return;
        }
        Method onPause;
        try {
            onPause = base.getMethod("onPause");
            onPause.setAccessible(true);
        } catch (Throwable error) {
            ModuleLog.w("未找到 BaseFragment.onPause: " + error);
            return;
        }
        XposedRuntime.hookMethod(onPause, new HookCallback() {
            @Override
            protected void afterHookedMethod(HookParam param) {
                try {
                    Object fragment = param.thisObject;
                    if (fragment == null || !COMBINED_FRAGMENT.equals(fragment.getClass().getName())) {
                        return;
                    }
                    Method getView = fragment.getClass().getMethod("getView");
                    getView.setAccessible(true);
                    Object view = getView.invoke(fragment);
                    if (view instanceof FullKeyboardView) {
                        FullKeyboardView keyboard = (FullKeyboardView) view;
                        keyboard.releaseAllKeys();
                        keyboard.setComboMode(false);
                        ModuleLog.i("离开电脑键盘页（onPause），已释放全键盘按键并关闭组合键模式");
                    }
                } catch (Throwable error) {
                    ModuleLog.e("onPause 清理全键盘状态失败", error);
                }
            }
        });
        ModuleLog.i("已挂钩电脑键盘 onPause 清理");
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... parameterTypes) {
        try {
            Method method = type.getMethod(name, parameterTypes);
            method.setAccessible(true);
            return method;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 把 FullKeyboardView 的键码事件转换成 UU远程 的 kbd_press/kbd_release 并通过父 Fragment 发送。 */
    private static final class TargetKeySender implements FullKeyboardView.KeyEventListener {
        private final Object fragment;
        private volatile Object state;
        private volatile Method sendMethod;
        private volatile boolean warned;
        private volatile boolean sendLogged;
        private final Method encoder;

        TargetKeySender(Object fragment, ClassLoader classLoader) {
            this.fragment = fragment;
            this.encoder = findEncoder(classLoader);
        }

        @Override
        public void onKey(int androidKeyCode, boolean down) {
            try {
                String raw = encodeKeyEvent(androidKeyCode, down);
                if (raw == null || raw.isEmpty()) {
                    return;
                }
                ensureSender();
                if (sendMethod == null || state == null) {
                    if (!warned) {
                        warned = true;
                        ModuleLog.w("全键盘找不到发送器（父 Fragment 或 O0 方法）；按键不会发送");
                    }
                    return;
                }
                sendMethod.invoke(state, raw);
                if (!sendLogged) {
                    sendLogged = true;
                    ModuleLog.i("全键盘首个按键已发送: keyCode=" + androidKeyCode
                            + ", down=" + down);
                }
            } catch (Throwable error) {
                if (!warned) {
                    warned = true;
                    ModuleLog.e("全键盘发送按键失败", error);
                }
            }
        }

        private void ensureSender() {
            if (state != null && sendMethod != null) {
                return;
            }
            try {
                Method getParent = fragment.getClass().getMethod("getParentFragment");
                getParent.setAccessible(true);
                Object parent = getParent.invoke(fragment);
                if (parent == null || !parent.getClass().getName().endsWith("ScreenKeyboardFragment")) {
                    return;
                }
                try {
                    Method isAdded = parent.getClass().getMethod("isAdded");
                    isAdded.setAccessible(true);
                    if (Boolean.FALSE.equals(isAdded.invoke(parent))) {
                        return;
                    }
                } catch (NoSuchMethodException ignored) {
                    // 没有 isAdded 时继续依赖 sendMethod 与异常保护
                }
                Object resolvedState = null;
                // 4.52: r()；4.53: p()。都要求返回的对象有 O0(String) 方法。
                for (String name : new String[]{"r", "p"}) {
                    try {
                        Method accessor = parent.getClass().getMethod(name);
                        Object candidate = accessor.invoke(parent);
                        if (candidate != null && findSendMethod(candidate) != null) {
                            resolvedState = candidate;
                            break;
                        }
                    } catch (NoSuchMethodException ignored) {
                        // 尝试下一个版本的方法名
                    }
                }
                if (resolvedState != null) {
                    state = resolvedState;
                    sendMethod = findSendMethod(resolvedState);
                }
            } catch (Throwable error) {
                if (!warned) {
                    warned = true;
                    ModuleLog.e("全键盘解析父 Fragment 失败", error);
                }
            }
        }

        private static Method findSendMethod(Object stateObject) {
            try {
                Method method = stateObject.getClass().getMethod("O0", String.class);
                method.setAccessible(true);
                return method;
            } catch (Throwable ignored) {
                return null;
            }
        }

        /** 4.52: ob.b.d；4.53: qb.b.d。找不到时退回同协议的手写 JSON。 */
        private static Method findEncoder(ClassLoader classLoader) {
            for (String encoderName : new String[]{"ob.b", "qb.b", "p213ob.b", "p242qb.b"}) {
                try {
                    Class<?> encoder = Class.forName(encoderName, false, classLoader);
                    Method d = encoder.getMethod("d", int.class, boolean.class);
                    if (Modifier.isStatic(d.getModifiers()) && d.getReturnType() == String.class) {
                        return d;
                    }
                } catch (Throwable ignored) {
                    // 尝试下一版本/兜底
                }
            }
            return null;
        }

        private String encodeKeyEvent(int keyCode, boolean down) {
            if (encoder != null) {
                try {
                    Object raw = encoder.invoke(null, keyCode, down);
                    if (raw instanceof String && !((String) raw).isEmpty()) return (String) raw;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // 编码器不匹配时仍然发送同协议的按键消息。
                }
            }
            return "{\"interrept\":true,\"action\":\"" + (down ? "kbd_press" : "kbd_release")
                    + "\",\"key\":" + keyCode + "}";
        }
    }
}
