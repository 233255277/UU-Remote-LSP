package com.dsh.uuremote.lsp;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** UU 4.53.1：捕获设置和本地手势层必须一起改变，不能用 view_only 模拟远程鼠标。 */
final class MouseHooks {
    private final boolean modern;
    private final boolean remote;
    private final boolean smart;
    private final Method capture, mode, ability, supports, read, write, legacySmart, owner, visibility, useRemote;
    private final Field viewOnly, screen, smartState, pointerOwner, localVisible;
    private final Object smartAbility;
    private final WeakHashMap<Object, Boolean> originals = new WeakHashMap<>();
    private boolean ready;

    static void install(ClassLoader loader, ModulePrefs.Snapshot prefs) {
        String choice = prefs.getString(ModuleInfo.KEY_MOUSE, "follow");
        if (!prefs.isEnabled() || !("local".equals(choice) || "remote".equals(choice)
                || "smart".equals(choice))) return;
        for (boolean modern : new boolean[]{false, true}) {
            try {
                new MouseHooks(loader, modern, choice).bind();
                ModuleLog.i("桌面鼠标模式: " + choice + (modern ? " (Compose)" : " (旧界面)"));
            } catch (Throwable error) {
                ModuleLog.w("鼠标接口不匹配，保留原生行为: " + error);
            }
        }
    }

    private MouseHooks(ClassLoader loader, boolean modern, String choice) throws Exception {
        this.modern = modern;
        remote = "remote".equals(choice);
        // 远端绘制时，本地指针不可见，UU 通过此状态走 finger_move_relative。
        smart = !"local".equals(choice);
        Class<?> vm = loader.loadClass(modern ? "h9.Y" : "Z9.Z");
        Class<?> pointer = loader.loadClass(modern ? "n9.i" : "J9.N");
        Class<?> flow = loader.loadClass("kf.Z");
        Class<?> caps = loader.loadClass("kc.f");
        Class<?> flag = loader.loadClass("kc.a");
        smartAbility = HookUtil.enumConstant(flag, "smart_mouse");
        if (smartAbility == null) throw new NoSuchFieldException("smart_mouse");
        supports = method(loader.loadClass("U3.f"), "G", boolean.class, caps, flag);
        ability = method(vm, modern ? "D" : "Y", caps);
        read = method(flow, "getValue", Object.class);
        write = method(flow, "l", void.class, Object.class);
        capture = method(vm, modern ? "X" : "L0", boolean.class);
        viewOnly = field(vm, modern ? "Q" : "M", flow);
        screen = modern ? field(vm, "M", flow) : null;
        mode = modern ? null : method(vm, "Q", String.class);
        smartState = modern ? field(vm, "t1", flow) : null;
        legacySmart = modern ? null : method(vm, "l0", loader.loadClass("kf.X"));
        Class<?> host = modern ? loader.loadClass("h9.H") : vm;
        pointerOwner = field(pointer, "d", host);
        owner = modern ? method(host, "y", vm) : null;
        localVisible = modern ? field(pointer, "l", flow) : null;
        useRemote = modern ? method(pointer, "C", boolean.class) : null;
        visibility = modern ? method(pointer, "x", void.class) : method(pointer, "m", void.class, boolean.class);
    }

    private static Method method(Class<?> type, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        Method method = type.getDeclaredMethod(name, args);
        if (method.getReturnType() != result) throw new NoSuchMethodException(type.getName() + "#" + name);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> type, String name, Class<?> expected) throws Exception {
        Field field = type.getDeclaredField(name);
        if (field.getType() != expected) throw new NoSuchFieldException(type.getName() + "#" + name);
        field.setAccessible(true);
        return field;
    }

    private void bind() {
        XposedRuntime.hookMethod(capture, new HookCallback() {
            @Override protected void afterHookedMethod(HookParam p) {
                if (!p.hasThrowable() && apply(p.thisObject)) p.setResult(remote);
            }
        });
        if (modern) {
            XposedRuntime.hookMethod(useRemote, new HookCallback() {
                @Override protected void afterHookedMethod(HookParam p) {
                    if (!p.hasThrowable() && remote && forPointer(p.thisObject)) p.setResult(true);
                }
            });
        }
        XposedRuntime.hookMethod(visibility, new HookCallback() {
            @Override protected void beforeHookedMethod(HookParam p) {
                if (!forPointer(p.thisObject) || !remote) return;
                if (!modern) {
                    p.args[0] = false;
                    return;
                }
                try {
                    // Compose 的 x() 还会在首次显示本地指针时主动发送居中坐标。
                    Object visible = localVisible.get(p.thisObject);
                    if (Boolean.TRUE.equals(read.invoke(visible))) write.invoke(visible, false);
                    p.setResult(null);
                } catch (ReflectiveOperationException error) {
                    ModuleLog.w("无法更新本地指针: " + error);
                }
            }
        });
        ready = true;
    }

    private boolean forPointer(Object pointer) {
        try {
            Object host = pointerOwner.get(pointer);
            return apply(modern ? owner.invoke(host) : host);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /** 只改当前会话的布尔状态，不修改原生 smart_mouse 持久值、输入方式或仅观看标志。 */
    private synchronized boolean apply(Object vm) {
        if (!ready || vm == null) return false;
        try {
            boolean desktop = modern
                    ? "MODE_INIT".equals(HookUtil.enumName(read.invoke(screen.get(vm))))
                    : "mode_desktop".equals(mode.invoke(vm));
            boolean active = desktop && HookUtil.enabled() && Boolean.FALSE.equals(read.invoke(viewOnly.get(vm)));
            if (active && smart) {
                active = Boolean.TRUE.equals(supports.invoke(null, ability.invoke(vm), smartAbility));
            }
            if (!active && !originals.containsKey(vm)) return false;
            Object state = modern ? smartState.get(vm) : legacySmart.invoke(vm);
            Object current = read.invoke(state);
            if (!(current instanceof Boolean)) return false;
            if (active) originals.putIfAbsent(vm, (Boolean) current);
            Boolean target = active ? Boolean.valueOf(smart) : originals.remove(vm);
            if (!target.equals(current)) write.invoke(state, target);
            return active;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 部分初始化的 presenter 或字段不匹配时不改变捕获策略。
            return false;
        }
    }
}
