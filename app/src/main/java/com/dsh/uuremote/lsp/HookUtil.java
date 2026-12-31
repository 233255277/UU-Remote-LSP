package com.dsh.uuremote.lsp;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** 业务 Hook 共用的反射/配置小工具（只在 UU远程 进程里使用）。 */
final class HookUtil {

    private HookUtil() {
    }

    static boolean enabled() {
        return TargetPrefs.cached().isEnabled();
    }

    /** 总开关与某个独立功能开关都为开。所有业务开关默认 true。 */
    static boolean feature(String key) {
        ModulePrefs.Snapshot snapshot = TargetPrefs.cached();
        return snapshot.isEnabled() && snapshot.getBoolean(key, true);
    }

    /** 按顺序尝试若干混淆类名，返回第一个存在的类。 */
    static Class<?> findClass(ClassLoader classLoader, String... names) {
        for (String name : names) {
            try {
                return Class.forName(name, false, classLoader);
            } catch (Throwable ignored) {
                // 尝试下一个候选名
            }
        }
        return null;
    }

    static String nameOf(Object object) {
        return object == null ? "null" : object.getClass().getName();
    }

    /** 沿类继承链找字段（支持被混淆后的字段名列表）。 */
    static Field findField(Class<?> type, String... names) {
        if (type == null) {
            return null;
        }
        Class<?> current = type;
        while (current != null) {
            for (String name : names) {
                try {
                    Field field = current.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException ignored) {
                    // 继续尝试
                } catch (Throwable ignored) {
                    return null;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    static Object getFieldValue(Object target, String... names) {
        if (target == null) {
            return null;
        }
        try {
            Field field = findField(target.getClass(), names);
            return field == null ? null : field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean truthy(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    /** 找出声明类中所有返回指定类型的无参/任意参数方法（用于卡顿提示选择器）。 */
    static List<Method> methodsReturning(Class<?> type, Class<?> returnType) {
        List<Method> result = new ArrayList<>();
        if (type == null || returnType == null) {
            return result;
        }
        try {
            for (Method method : type.getDeclaredMethods()) {
                if (returnType.isAssignableFrom(method.getReturnType())) {
                    method.setAccessible(true);
                    result.add(method);
                }
            }
        } catch (Throwable ignored) {
            // 返回已收集的
        }
        return result;
    }

    /** 通过枚举常量名取枚举值；也兼容 JADX 还原失败、实际仍继承 Enum 的类。 */
    static Object enumConstant(Class<?> enumType, String constantName) {
        if (enumType == null) {
            return null;
        }
        try {
            Object[] constants = enumType.getEnumConstants();
            if (constants == null || constants.length == 0) {
                // Class.forName(..., false) 不会初始化枚举；values() 会触发初始化并拿到真实常量。
                Method values = enumType.getMethod("values");
                values.setAccessible(true);
                Object raw = values.invoke(null);
                if (raw instanceof Object[]) {
                    constants = (Object[]) raw;
                }
            }
            if (constants != null) {
                for (Object constant : constants) {
                    String name = null;
                    try {
                        Method nameMethod = constant.getClass().getMethod("name");
                        Object value = nameMethod.invoke(constant);
                        if (value instanceof String) {
                            name = (String) value;
                        }
                    } catch (Throwable ignored) {
                        // 退回 toString
                    }
                    if (name == null) {
                        name = String.valueOf(constant);
                    }
                    if (constantName.equals(name)) {
                        return constant;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 继续按普通类扫描
        }
        try {
            for (Field field : enumType.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) || !enumType.isAssignableFrom(field.getType())) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(null);
                if (value != null && constantName.equals(String.valueOf(value))) {
                    return value;
                }
            }
        } catch (Throwable ignored) {
            // 忽略
        }
        return null;
    }

    static String enumName(Object value) {
        if (value == null) {
            return "";
        }
        try {
            if (value instanceof Enum) {
                return ((Enum<?>) value).name();
            }
        } catch (Throwable ignored) {
            // 继续
        }
        return String.valueOf(value);
    }

    /** 读取目标 App 的 R$id / R$string 数值（模块不依赖目标 R 类）。 */
    static int targetId(ClassLoader classLoader, String kind, String name) {
        try {
            Class<?> r = Class.forName("com.netease.uuremote.R$" + kind, false, classLoader);
            Field field = r.getField(name);
            return field.getInt(null);
        } catch (Throwable error) {
            ModuleLog.w("读取目标资源 ID 失败: R$" + kind + "." + name + " -> " + error);
            return 0;
        }
    }

    /**
     * 构造一个未挂载到界面、内容齐全的占位隐私提示视图。
     * 目标代码会把它包进 O9.H/O8.U 并继续按 R.id.icon / R.id.title 查找，
     * 因为不挂到 ViewParent 上，即使其后再 setVisibility(VISIBLE) 也不会显示。
     */
    static View makePrivacyHintPlaceholder(ViewStub stub, ClassLoader classLoader) throws Throwable {
        Context context = stub.getContext();
        Class<?> constraintLayout = Class.forName(
                "androidx.constraintlayout.widget.ConstraintLayout", false, classLoader);
        Constructor<?> constructor = constraintLayout.getConstructor(Context.class);
        ViewGroup root = (ViewGroup) constructor.newInstance(context);

        int iconId = targetId(classLoader, "id", "icon");
        int titleId = targetId(classLoader, "id", "title");
        View icon = new View(context);
        icon.setId(iconId);
        root.addView(icon);
        TextView title = new TextView(context);
        title.setId(titleId);
        root.addView(title);
        root.setId(targetId(classLoader, "id", "privacySecurityHintLayout"));
        root.setVisibility(View.GONE);
        return root;
    }
}
