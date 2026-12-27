package com.dsh.uuremote.lsp;

import android.view.View;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;


/**
 * 屏蔽手机主控端上最烦人的几类提示，每类一个独立开关：
 *
 * A. 网络 / 显卡驱动卡顿提示（独立开关：网络、显卡驱动）
 *    UU远程 4.52.0 有两条显示链，共用四个类型选择器：
 *      - 旧界面：T9.j，Mf.a.f / P.h.f；新界面：f9.u，Mf.a.e / P.h.e；
 *      - 4.53.0：V9.j（Of.a.e / P.g.e）与 g9.u（Of.a.g / P.g.g）。
 *    在 after 里把 NETWORK_* / DEVICE_UPGRADE_DRIVER 改成 NONE，其他卡顿提示保留。
 *
 * B. 被控端更新提示（独立开关）
 *    H9/C0（4.52）/ J9/F0（4.53）的 onTriggerUpdateDialogEvent / onTriggerUpdateToastEvent
 *    是“更新被控端 UU远程”气泡、倒计时、版本过低弹窗的统一入口，入口直接吞掉。
 *    另用 com.remote.app.ui.view.c 的文本兜底过滤更新浮条。
 *
 * C. 隐私防护提示（独立开关）
 *    P1：控制中心 privacySecurityHintLayout（“隐私安全状态需关注”），按资源 id 强制隐藏；
 *    P2：进入桌面远控时的“被控端防窥模式未设置”浮条。旧界面 H9/U 走 com.remote.app.ui.view.c；
 *        新界面 f9.I/f9.J 走 f9.b 的提示队列（“不再提示”样式）。两处都按文案兜底过滤，
 *        不跳过 Presenter，避免破坏其生命周期。
 *    P3：点击“隐私屏保/隐私防护”时出现、文字含“隐私防护”的引导弹窗。只按文案过滤
 *        k8.c.m（4.52）/ io.sentry.hints.i.o（4.53），不影响同一 helper 的会员弹窗。
 */
final class PromptHooks {

    /**
     * 4.52：Mf.a/P.h 会返回旧 T9.j 与新 f9.u；
     * 4.53：Of.a/P.g 返回 V9.j 与 g9.u。
     */
    private static final String[][] LAGGING_IMPLS = {
            {"Mf.a", "P.h"},
            {"Of.a", "P.g"},
    };
    private static final String[][] LAGGING_ENUMS = {
            {"T9.j", "f9.u"},
            {"V9.j", "g9.u"},
    };

    private static final String[] UPDATE_PRESENTERS = {"H9.C0", "J9.F0"};
    /** 浮条文本兜底：更新气泡 / 倒计时。 */
    private static final String[] UPDATE_TEXT_MARKERS = {
            "需要更新被控端", "重启软件完成更新",
    };
    /** 浮条文本兜底：隐私 P2。 */
    private static final String[] PRIVACY_TEXT_MARKERS = {
            "被控端防窥模式未设置",
    };

    /** 记录每个浮条最近一次设置的文本（弱引用，不阻止回收）。 */
    private static final WeakHashMap<Object, String> TIP_TEXT =
            new WeakHashMap<>();
    /** 同进程内每个隐私 Presenter 只记录一次跳过日志，避免刷屏。 */
    private static final Set<String> sPrivacyPresenterLogged =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private PromptHooks() {
    }

    static void install(ClassLoader classLoader) {
        hookLaggingHints(classLoader);
        hookUpdatePrompts(classLoader);
        hookTipTextFilter(classLoader);
        hookNewTipTextFilter(classLoader);
        hookPrivacyPresenters(classLoader);
        hookPrivacyHint(classLoader);
        hookPrivacyEducationPopup(classLoader);
    }

    // ------------------------------------------------------------------ 卡顿提示

    private static void hookLaggingHints(ClassLoader classLoader) {
        int hooked = 0;
        int enumsResolved = 0;
        for (int group = 0; group < LAGGING_ENUMS.length; group++) {
            for (String enumName : LAGGING_ENUMS[group]) {
                Class<?> enumClass = HookUtil.findClass(classLoader, enumName);
                Object none = enumClass == null ? null : HookUtil.enumConstant(enumClass, "NONE");
                ModuleLog.i("卡顿提示枚举探测: " + enumName + " class=" + (enumClass != null)
                        + " none=" + (none != null));
                if (enumClass == null || none == null) {
                    continue;
                }
                enumsResolved++;
                for (String implName : LAGGING_IMPLS[group]) {
                    Class<?> impl = HookUtil.findClass(classLoader, implName);
                    if (impl == null) {
                        continue;
                    }
                    List<Method> methods = HookUtil.methodsReturning(impl, enumClass);
                    for (Method method : methods) {
                        try {
                            XposedRuntime.hookMethod(method, new HookCallback() {
                                @Override
                                protected void afterHookedMethod(HookParam param) {
                                    try {
                                        if (!HookUtil.enabled()) {
                                            return;
                                        }
                                        Object result = param.getResult();
                                        String type = HookUtil.enumName(result);
                                        boolean network = type.startsWith("NETWORK_");
                                        boolean driver = "DEVICE_UPGRADE_DRIVER".equals(type);
                                        if (!network && !driver) {
                                            return;
                                        }
                                        if (network && !HookUtil.feature(ModuleInfo.KEY_HIDE_NETWORK_HINT)) {
                                            return;
                                        }
                                        if (driver && !HookUtil.feature(ModuleInfo.KEY_HIDE_GPU_DRIVER)) {
                                            return;
                                        }
                                        param.setResult(none);
                                        ModuleLog.i("已屏蔽卡顿提示: " + type);
                                    } catch (Throwable error) {
                                        ModuleLog.e("卡顿提示 Hook 异常", error);
                                    }
                                }
                            });
                            hooked++;
                            ModuleLog.i("已挂钩卡顿提示选择器: " + implName + "#" + method.getName()
                                    + " -> " + enumName);
                        } catch (Throwable error) {
                            ModuleLog.e("挂钩卡顿提示失败: " + implName + "#" + method.getName(), error);
                        }
                    }
                }
            }
        }
        if (hooked == 0) {
            ModuleLog.w("未找到卡顿提示选择器，跳过网络/显卡驱动提示屏蔽（可能 UU远程 版本已变化）");
        } else {
            ModuleLog.i("卡顿提示选择器共挂钩 " + hooked + " 个方法（枚举 " + enumsResolved + " 个）");
        }
    }

    // ------------------------------------------------------------------ 被控端更新提示

    private static void hookUpdatePrompts(ClassLoader classLoader) {
        int hooked = 0;
        for (String className : UPDATE_PRESENTERS) {
            Class<?> presenter = HookUtil.findClass(classLoader, className);
            if (presenter == null) {
                continue;
            }
            try {
                for (String eventMethod : new String[]{
                        "onTriggerUpdateDialogEvent", "onTriggerUpdateToastEvent"}) {
                    XposedRuntime.hookAllMethods(presenter, eventMethod, new HookCallback() {
                        @Override
                        protected void beforeHookedMethod(HookParam param) {
                            try {
                                if (HookUtil.feature(ModuleInfo.KEY_HIDE_PEER_UPDATE)) {
                                    param.setResult(null);
                                    ModuleLog.i("已吞掉被控端更新提示事件: " + presenter.getName()
                                            + "." + eventMethod);
                                }
                            } catch (Throwable error) {
                                ModuleLog.e("更新提示事件 Hook 异常", error);
                            }
                        }
                    });
                }
                hooked++;
                ModuleLog.i("已挂钩被控端更新提示事件: " + className + ".onTriggerUpdate*");
            } catch (Throwable error) {
                ModuleLog.e("挂钩被控端更新提示失败: " + className, error);
            }
        }
        if (hooked == 0) {
            ModuleLog.w("未找到被控端更新提示 Presenter，跳过（可能 UU远程 版本已变化）");
        }
    }

    /**
     * 浮条统一实现 com.remote.app.ui.view.c 的文本兜底过滤。
     * 覆盖：更新被控端气泡/倒计时（P0-5）、隐私 P2 浮条（H2），以及未来从别的路径创建的同文案浮条。
     */
    private static void hookTipTextFilter(ClassLoader classLoader) {
        Class<?> tipClass = HookUtil.findClass(classLoader, "com.remote.app.ui.view.c");
        if (tipClass == null) {
            ModuleLog.w("未找到 com.remote.app.ui.view.c，跳过浮条文本兜底");
            return;
        }
        try {
            XposedRuntime.hookAllMethods(tipClass, "d", new HookCallback() {
                @Override
                protected void afterHookedMethod(HookParam param) {
                    try {
                        if (param.args == null || param.args.length < 2
                                || !(param.args[0] instanceof String)) {
                            return;
                        }
                        String text = (String) param.args[0];
                        synchronized (TIP_TEXT) {
                            TIP_TEXT.put(param.thisObject, text);
                        }
                        if (!isBlockedTip(text)) {
                            return;
                        }
                        // 文本是在浮条已经显示后再更新（倒计时/隐私状态）的话，立即隐藏，避免闪现。
                        if (isTipShown(param.thisObject)) {
                            hideTip(param.thisObject);
                            ModuleLog.i("已隐藏被屏蔽浮条文本: " + text);
                        }
                    } catch (Throwable error) {
                        ModuleLog.e("浮条文本 d() Hook 异常", error);
                    }
                }
            });
            XposedRuntime.hookAllMethods(tipClass, "e", new HookCallback() {
                @Override
                protected void beforeHookedMethod(HookParam param) {
                    try {
                        String text;
                        synchronized (TIP_TEXT) {
                            text = TIP_TEXT.get(param.thisObject);
                        }
                        if (text == null || !isBlockedTip(text)) {
                            return;
                        }
                        param.setResult(null);
                        ModuleLog.i("已拦截被屏蔽浮条显示: " + text);
                    } catch (Throwable error) {
                        ModuleLog.e("浮条 e() Hook 异常", error);
                    }
                }
            });
            ModuleLog.i("已挂钩浮条文本兜底: com.remote.app.ui.view.c.d/e");
        } catch (Throwable error) {
            ModuleLog.e("挂钩浮条文本兜底失败", error);
        }
    }

    /**
     * 在隐私提示 Presenter 入口直接跳过提醒，作为文案过滤之外的第二道保险：
     *   - 新界面 f9.J.e()（对应源码 p083f9.J）：会根据被控端隐私状态触发 f9.I 协程，
     *     最终调用 f9.b 显示“被控端防窥模式未设置”；
     *   - 旧界面 H9.U.e()（对应源码 H9.U）：同类旧界面入口。
     * 这两个 Presenter 的 e() 只负责隐私提醒，不负责隐私设置页面本身；
     * 开启“隐私防护提示”开关时跳过整个提醒触发，不显示提示，也不改变被控端状态。
     */
    private static void hookPrivacyPresenters(ClassLoader classLoader) {
        String[] presenters = {"f9.J", "H9.U"};
        for (final String className : presenters) {
            Class<?> presenter = HookUtil.findClass(classLoader, className);
            if (presenter == null) {
                continue;
            }
            Method target = null;
            for (Method method : presenter.getDeclaredMethods()) {
                if ("e".equals(method.getName()) && method.getParameterTypes().length == 0) {
                    target = method;
                    break;
                }
            }
            if (target == null) {
                ModuleLog.w("未找到隐私提示 Presenter 入口: " + className + ".e()");
                continue;
            }
            try {
                XposedRuntime.hookMethod(target, new HookCallback() {
                    @Override
                    protected void beforeHookedMethod(HookParam param) {
                        try {
                            if (!HookUtil.feature(ModuleInfo.KEY_HIDE_PRIVACY)) {
                                return;
                            }
                            param.setResult(null);
                            if (sPrivacyPresenterLogged.add(className)) {
                                ModuleLog.i("已跳过隐私提示触发: " + className + ".e()");
                            }
                        } catch (Throwable error) {
                            ModuleLog.e("隐私提示 Presenter Hook 异常: " + className, error);
                        }
                    }
                });
                ModuleLog.i("已挂钩隐私提示触发入口: " + className + ".e()");
            } catch (Throwable error) {
                ModuleLog.e("挂钩隐私提示 Presenter 失败: " + className + ".e()", error);
            }
        }
    }

    /**
     * 新界面的提示队列 f9.b（对应源码 p083f9.C1912b）：
     * 静态 b(queue, text, action, dismissible, duration, onClick, onDismiss, flags) 返回 long id。
     * 4.52 的“被控端防窥模式未设置”由 f9.I 调用这里显示，之前只 Hook 了旧界面 c，因此漏掉。
     */
    private static void hookNewTipTextFilter(ClassLoader classLoader) {
        Class<?> tipQueue = HookUtil.findClass(classLoader, "f9.b");
        if (tipQueue == null) {
            ModuleLog.i("未找到新界面提示队列 f9.b（可能当前不是新界面版本），跳过新提示兜底");
            return;
        }
        try {
            XposedRuntime.hookAllMethods(tipQueue, "b", new HookCallback() {
                @Override
                protected void beforeHookedMethod(HookParam param) {
                    try {
                        if (param.args == null || param.args.length < 2
                                || !(param.args[1] instanceof String)) {
                            return;
                        }
                        String text = (String) param.args[1];
                        if (!isBlockedTip(text)) {
                            return;
                        }
                        param.setResult(0L);
                        ModuleLog.i("已拦截新界面提示条: " + text);
                    } catch (Throwable error) {
                        ModuleLog.e("新界面提示条 f9.b Hook 异常", error);
                    }
                }
            });
            ModuleLog.i("已挂钩新界面提示条文本兜底: f9.b.b");
        } catch (Throwable error) {
            ModuleLog.e("挂钩新界面提示条失败", error);
        }
    }

    private static boolean isBlockedTip(String text) {
        if (text == null) {
            return false;
        }
        if (HookUtil.feature(ModuleInfo.KEY_HIDE_PEER_UPDATE)) {
            for (String marker : UPDATE_TEXT_MARKERS) {
                if (text.contains(marker)) {
                    return true;
                }
            }
        }
        if (HookUtil.feature(ModuleInfo.KEY_HIDE_PRIVACY)) {
            for (String marker : PRIVACY_TEXT_MARKERS) {
                if (text.contains(marker)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isTipShown(Object tip) {
        try {
            Method b = tip.getClass().getMethod("b");
            b.setAccessible(true);
            Object value = b.invoke(tip);
            return HookUtil.truthy(value);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hideTip(Object tip) {
        try {
            Method a = tip.getClass().getMethod("a");
            a.setAccessible(true);
            a.invoke(tip);
        } catch (Throwable ignored) {
            // 忽略
        }
    }

    // ------------------------------------------------------------------ 隐私提示

    /** P1：控制中心“隐私安全状态需关注”状态条，按资源 id 强制保持 GONE（不改隐私状态本身）。 */
    private static void hookPrivacyHint(ClassLoader classLoader) {
        try {
            // 只对目标视图 id 生效；其它 View 的 setVisibility 完全不受影响。
            // 目标 App 的 R$id 被 R8 处理后不一定可反射，改为第一次触发时用目标 Resources 按资源名解析。
            XposedRuntime.hookAllMethods(View.class, "setVisibility", new HookCallback() {
                @Override
                protected void beforeHookedMethod(HookParam param) {
                    try {
                        if (!HookUtil.feature(ModuleInfo.KEY_HIDE_PRIVACY)) {
                            return;
                        }
                        if (!(param.thisObject instanceof View)) {
                            return;
                        }
                        View view = (View) param.thisObject;
                        if (view.getId() != resolvePrivacyHintId(view)) {
                            return;
                        }
                        if (param.args != null && param.args.length > 0
                                && Integer.valueOf(View.VISIBLE).equals(param.args[0])) {
                            param.args[0] = View.GONE;
                            if (!sPrivacyHiddenLogged) {
                                sPrivacyHiddenLogged = true;
                                ModuleLog.i("已隐藏隐私安全状态条（privacySecurityHintLayout）");
                            }
                        }
                    } catch (Throwable error) {
                        ModuleLog.e("隐私状态条 Hook 异常", error);
                    }
                }
            });
            ModuleLog.i("已挂钩隐私状态条 setVisibility: privacySecurityHintLayout");
        } catch (Throwable error) {
            ModuleLog.e("挂钩隐私状态条失败", error);
        }
    }

    /**
     * P3：隐私防护引导弹窗（“开启后支持自定义隐私防护，一键隐藏桌面画面……”）。
     * 该弹窗由通用弹窗 helper 显示，helper 也负责会员/VIP 引导，因此必须按参数文本过滤。
     * 4.52: k8.c.m(Context, m5.d, a9.h)；4.53: io.sentry.hints.i.o(Context, Qf.l, a9.i)。
     * 不跳过 Presenter，只跳过这一次显示调用。
     */
    private static void hookPrivacyEducationPopup(ClassLoader classLoader) {
        int hooked = 0;
        String[][] helpers = {
                {"k8.c", "m", "3"},
                {"io.sentry.hints.i", "o", "3"},
        };
        for (String[] helper : helpers) {
            Class<?> helperClass = HookUtil.findClass(classLoader, helper[0]);
            if (helperClass == null) {
                continue;
            }
            int expectedArgs = Integer.parseInt(helper[2]);
            for (Method method : helperClass.getDeclaredMethods()) {
                if (!helper[1].equals(method.getName())
                        || method.getParameterTypes().length != expectedArgs) {
                    continue;
                }
                try {
                    XposedRuntime.hookMethod(method, new HookCallback() {
                        @Override
                        protected void beforeHookedMethod(HookParam param) {
                            try {
                                if (!HookUtil.feature(ModuleInfo.KEY_HIDE_PRIVACY)) {
                                    return;
                                }
                                if (param.args == null) {
                                    return;
                                }
                                for (Object arg : param.args) {
                                    if (containsText(arg, "隐私防护")) {
                                        param.setResult(null);
                                        ModuleLog.i("已拦截隐私防护引导弹窗: "
                                                + helper[0] + "." + helper[1]);
                                        return;
                                    }
                                }
                            } catch (Throwable error) {
                                ModuleLog.e("隐私引导弹窗 Hook 异常", error);
                            }
                        }
                    });
                    hooked++;
                    ModuleLog.i("已挂钩隐私防护引导弹窗 helper: " + helper[0] + "." + helper[1]);
                } catch (Throwable error) {
                    ModuleLog.e("挂钩隐私引导弹窗失败: " + helper[0] + "." + helper[1], error);
                }
            }
        }
        if (hooked == 0) {
            ModuleLog.w("未找到隐私防护引导弹窗 helper，跳过 P3（可能 UU远程 版本已变化）");
        }
    }

    /** 判断参数自身/toString/字段里是否包含指定文案；用于配置对象 toString 不完整的备选。 */
    private static boolean containsText(Object arg, String needle) {
        if (arg == null) {
            return false;
        }
        if (arg instanceof CharSequence) {
            return arg.toString().contains(needle);
        }
        String text = String.valueOf(arg);
        if (text.contains(needle)) {
            return true;
        }
        if (arg instanceof Number || arg instanceof Boolean || arg instanceof android.content.Context) {
            return false;
        }
        try {
            for (java.lang.reflect.Field field : arg.getClass().getDeclaredFields()) {
                if (field.getType() != String.class
                        && !CharSequence.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(arg);
                if (value instanceof CharSequence && value.toString().contains(needle)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // 字段扫描失败就认为不匹配，避免误伤会员弹窗
        }
        return false;
    }

    private static volatile int sPrivacyHintId;
    private static volatile boolean sPrivacyHiddenLogged;

    /** 4.52/4.53 控制中心状态条的 id；按资源名解析，失败时退回已知值。 */
    private static int resolvePrivacyHintId(View view) {
        int id = sPrivacyHintId;
        if (id != 0) {
            return id;
        }
        try {
            id = view.getResources().getIdentifier(
                    "privacySecurityHintLayout", "id", ModuleInfo.TARGET_PACKAGE);
        } catch (Throwable ignored) {
            // 继续用已知值兜底
        }
        if (id == 0) {
            id = 0x7f0b047b; // UU远程 4.52.0 / 4.53.0
        }
        sPrivacyHintId = id;
        if (id != 0x7f0b047b) {
            ModuleLog.i("privacySecurityHintLayout 资源 ID 解析为 0x" + Integer.toHexString(id));
        }
        return id;
    }

}
