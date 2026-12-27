package com.dsh.uuremote.lsp;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 只屏蔽 UU远程 自身的“强制更新”，普通更新提示保持原样。
 *
 * 4.52.0 的两条显示路径都先判断是否强制：
 *   1. 新 Compose 界面：O4.c.K / O4.c.L 在显示前拿到 fd.n（ForceUpdateInfo），
 *      其字段 h 是 fd.g 更新类型；只有 h == fd.g.b（FORCE）时才显示“关闭应用”的强制更新，
 *      其他类型（REMIND / DAILY）显示“暂不更新”，属于普通提示，必须放行。
 *   2. XUpdate 旧路径：te.c.e 的 UpdateEntity 字段 b（JADX 名 f32283b）为强制标记；
 *      仅在 true 时跳过，普通更新弹窗放行。
 *
 * 判断字段用运行时短名（h / b），并提供 JADX 别名与 FORCE 枚举名兜底；
 * 无法判断是否强制时选择放行，避免误伤普通更新提示。
 */
final class SelfUpdateHooks {

    private static final String COMPOSE_DIALOG_CLASS = "O4.c";
    private static final String XUPDATE_PROMPTER_CLASS = "te.c";

    private static volatile boolean sLoggedComposeForceBlocked;
    private static volatile boolean sLoggedXUpdateForceBlocked;
    private static volatile boolean sLoggedOptionalCompose;
    private static volatile boolean sLoggedOptionalXUpdate;
    private static volatile boolean sLoggedUnknownCompose;
    private static volatile boolean sLoggedUnknownXUpdate;

    private SelfUpdateHooks() {
    }

    static void install(ClassLoader classLoader) {
        installComposeDialogHooks(classLoader);
        installXUpdatePromptHook(classLoader);
    }

    /** 新 Compose 界面：O4.c.K(fd.n, onConfirm, onReject, Composer, int) / L(fd.n, int, ...)。 */
    private static void installComposeDialogHooks(ClassLoader classLoader) {
        Class<?> dialog = HookUtil.findClass(classLoader, COMPOSE_DIALOG_CLASS);
        if (dialog == null) {
            ModuleLog.w("未找到自身更新弹窗入口 " + COMPOSE_DIALOG_CLASS + "，跳过 Compose 强制更新屏蔽");
            return;
        }
        int hooked = 0;
        for (Method method : dialog.getDeclaredMethods()) {
            final String name = method.getName();
            final int args = method.getParameterTypes().length;
            if (!(("K".equals(name) && args == 5) || ("L".equals(name) && args == 6))) {
                continue;
            }
            try {
                method.setAccessible(true);
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            if (!HookUtil.feature(ModuleInfo.KEY_HIDE_SELF_FORCE_UPDATE)) {
                                return;
                            }
                            Object updateInfo = param.args != null && param.args.length > 0
                                    ? param.args[0] : null;
                            Boolean forced = updateInfoIsForced(updateInfo);
                            if (forced == null) {
                                if (!sLoggedUnknownCompose) {
                                    sLoggedUnknownCompose = true;
                                    ModuleLog.w("无法判断自身更新是否强制，已放行: " + COMPOSE_DIALOG_CLASS + "." + name);
                                }
                                return;
                            }
                            if (!forced) {
                                if (!sLoggedOptionalCompose) {
                                    sLoggedOptionalCompose = true;
                                    ModuleLog.i("普通自身更新提示已保留: " + COMPOSE_DIALOG_CLASS + "." + name);
                                }
                                return;
                            }
                            param.setResult(null);
                            if (!sLoggedComposeForceBlocked) {
                                sLoggedComposeForceBlocked = true;
                                ModuleLog.i("已拦截 UU远程 强制更新弹窗: " + COMPOSE_DIALOG_CLASS + "." + name);
                            }
                        } catch (Throwable error) {
                            ModuleLog.e("自身强制更新弹窗 Hook 异常", error);
                        }
                    }
                });
                hooked++;
                ModuleLog.i("已挂钩自身更新弹窗: " + COMPOSE_DIALOG_CLASS + "." + name);
            } catch (Throwable error) {
                ModuleLog.e("挂钩自身更新弹窗失败: " + COMPOSE_DIALOG_CLASS + "." + name, error);
            }
        }
        if (hooked == 0) {
            ModuleLog.w("未找到 O4.c.K / O4.c.L 自身更新弹窗方法，可能 UU远程 版本已变化");
        }
    }

    /** XUpdate 旧路径：te.c.e(UpdateEntity, ne.c, PromptEntity)。 */
    private static void installXUpdatePromptHook(ClassLoader classLoader) {
        Class<?> prompter = HookUtil.findClass(classLoader, XUPDATE_PROMPTER_CLASS);
        if (prompter == null) {
            ModuleLog.w("未找到 XUpdate prompter " + XUPDATE_PROMPTER_CLASS + "，跳过 XUpdate 强制更新屏蔽");
            return;
        }
        int hooked = 0;
        for (Method method : prompter.getDeclaredMethods()) {
            if (!"e".equals(method.getName()) || method.getParameterTypes().length != 3) {
                continue;
            }
            try {
                method.setAccessible(true);
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            if (!HookUtil.feature(ModuleInfo.KEY_HIDE_SELF_FORCE_UPDATE)) {
                                return;
                            }
                            Object entity = param.args != null && param.args.length > 0
                                    ? param.args[0] : null;
                            Boolean forced = updateEntityIsForced(entity);
                            if (forced == null) {
                                if (!sLoggedUnknownXUpdate) {
                                    sLoggedUnknownXUpdate = true;
                                    ModuleLog.w("无法判断 XUpdate 是否强制，已放行: " + XUPDATE_PROMPTER_CLASS + ".e");
                                }
                                return;
                            }
                            if (!forced) {
                                if (!sLoggedOptionalXUpdate) {
                                    sLoggedOptionalXUpdate = true;
                                    ModuleLog.i("普通 XUpdate 更新提示已保留: " + XUPDATE_PROMPTER_CLASS + ".e");
                                }
                                return;
                            }
                            param.setResult(null);
                            if (!sLoggedXUpdateForceBlocked) {
                                sLoggedXUpdateForceBlocked = true;
                                ModuleLog.i("已拦截 XUpdate 强制更新弹窗: " + XUPDATE_PROMPTER_CLASS + ".e");
                            }
                        } catch (Throwable error) {
                            ModuleLog.e("XUpdate 强制更新弹窗 Hook 异常", error);
                        }
                    }
                });
                hooked++;
                ModuleLog.i("已挂钩 XUpdate 自身更新弹窗: " + XUPDATE_PROMPTER_CLASS + ".e");
            } catch (Throwable error) {
                ModuleLog.e("挂钩 XUpdate 自身更新弹窗失败: " + XUPDATE_PROMPTER_CLASS + ".e", error);
            }
        }
        if (hooked == 0) {
            ModuleLog.w("未找到 te.c.e 方法，可能 UU远程 版本已变化");
        }
    }

    /**
     * fd.n 是否强制更新：h == fd.g.b（FORCE）。
     * 字段读不到时返回 null；读到了且不是 FORCE 返回 false（放行普通提示）。
     */
    private static Boolean updateInfoIsForced(Object info) {
        if (info == null) {
            return null;
        }
        Object updateType = readField(info, "h", "f36045h");
        if (updateType != null) {
            Object forceType = readStaticField(updateType.getClass(), "b", "f36028b");
            if (forceType != null) {
                return updateType == forceType;
            }
            if (updateType instanceof Enum) {
                return "FORCE".equals(((Enum<?>) updateType).name());
            }
            return "FORCE".equals(String.valueOf(updateType));
        }
        // 兼容字段名变化：userExternalForceUpgrade 为 true 时也视为强制
        Object externalForce = readField(info, "f", "f36043f");
        if (externalForce instanceof Boolean) {
            return (Boolean) externalForce;
        }
        return null;
    }

    /** XUpdate UpdateEntity 是否强制：字段 b（JADX f32283b）为 true。 */
    private static Boolean updateEntityIsForced(Object entity) {
        if (entity == null) {
            return null;
        }
        Object value = readField(entity, "b", "f32283b");
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        try {
            Method isForce = entity.getClass().getMethod("isForce");
            Object result = isForce.invoke(entity);
            if (result instanceof Boolean) {
                return (Boolean) result;
            }
        } catch (Throwable ignored) {
            // 继续按未知处理
        }
        return null;
    }

    private static Object readField(Object target, String... names) {
        if (target == null) {
            return null;
        }
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : names) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return field.get(target);
                } catch (Throwable ignored) {
                    // 尝试下一个名字/父类
                }
            }
        }
        return null;
    }

    private static Object readStaticField(Class<?> type, String... names) {
        if (type == null) {
            return null;
        }
        for (String name : names) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(null);
            } catch (Throwable ignored) {
                // 尝试下一个名字
            }
        }
        return null;
    }
}
