package com.dsh.uuremote.lsp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 模块配置读取/写入的公共入口（主源集，模块 App 与 Hook 进程共用常量与快照类型）。
 *
 * 本类不引用任何 Xposed 类，模块 App 进程加载它不会触发 NoClassDefFoundError；
 * 目标进程里读 New XSharedPreferences 的逻辑在 legacy 源集的 {@code TargetPrefs} 里。
 *
 * 配置存放：SharedPreferences 文件 {@link ModuleInfo#PREFS_NAME}。
 *  - 模块 App 写：{@link #ui(Context)}，必须用 MODE_WORLD_READABLE（LSPosed New XSharedPreferences
 *    会接管 checkMode 与 prefs 目录），否则 UU远程 进程里的 XSharedPreferences 读不到。
 *  - Hook 读：TargetPrefs（XSharedPreferences）优先，读不到时回退到 {@link #loadViaProvider(Context)}
 *    的只读 ContentProvider，以兼容 New XSharedPreferences 被限制/后续版本移除的情况。
 */
public final class ModulePrefs {

    private ModulePrefs() {
    }

    /** 设置页用的 SharedPreferences；New XSharedPreferences 未启用时退回私有模式（写入仍可用，但 Hook 可能读不到）。 */
    public static SharedPreferences ui(Context context) {
        try {
            //noinspection deprecation
            return context.getSharedPreferences(ModuleInfo.PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            return context.getSharedPreferences(ModuleInfo.PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    /** 当前进程是否被 LSPosed 的 New XSharedPreferences 接管（MODE_WORLD_READABLE 是否被允许）。 */
    public static boolean supportsWorldReadablePrefs(Context context) {
        try {
            //noinspection deprecation
            context.getSharedPreferences(ModuleInfo.PREFS_NAME, Context.MODE_WORLD_READABLE);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    /**
     * 经模块 App 的只读 ContentProvider 读取配置（模块 App 不在前台/未启动也可用）。
     * 仅作 XSharedPreferences 的兜底；失败返回空快照（调用方用默认值）。
     */
    public static Snapshot loadViaProvider(Context context) {
        if (context == null) {
            return Snapshot.EMPTY;
        }
        try {
            Bundle result = context.getContentResolver().call(
                    Uri.parse("content://" + ModuleInfo.PREFS_AUTHORITY),
                    PrefsProvider.METHOD_GET_ALL, null, null);
            if (result == null) {
                return Snapshot.EMPTY;
            }
            Map<String, Object> values = new HashMap<>();
            for (String key : result.keySet()) {
                Object value = result.get(key);
                if (value == null || key == null) {
                    continue;
                }
                if (value instanceof ArrayList) {
                    Set<String> set = new HashSet<>();
                    for (Object item : (ArrayList<?>) value) {
                        set.add(String.valueOf(item));
                    }
                    values.put(key, set);
                } else {
                    values.put(key, value);
                }
            }
            return Snapshot.of(values);
        } catch (Throwable ignored) {
            return Snapshot.EMPTY;
        }
    }

    /** 配置只读快照：一次读出，之后调用方随意 getXxx(key, default)。 */
    public static final class Snapshot {
        public static final Snapshot EMPTY = new Snapshot(Collections.<String, Object>emptyMap());

        private final Map<String, Object> mValues;

        private Snapshot(Map<String, Object> values) {
            mValues = Collections.unmodifiableMap(new HashMap<>(values));
        }

        public static Snapshot of(Map<String, ?> values) {
            Map<String, Object> copy = new HashMap<>();
            if (values != null) {
                for (Map.Entry<String, ?> entry : values.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        copy.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            return copy.isEmpty() ? EMPTY : new Snapshot(copy);
        }

        /** 模块总开关，默认开启（用户没进过设置页时也生效）。 */
        public boolean isEnabled() {
            return getBoolean(ModuleInfo.KEY_ENABLED, true);
        }

        public boolean getBoolean(String key, boolean defaultValue) {
            Object value = mValues.get(key);
            if (value instanceof Boolean) {
                return (Boolean) value;
            }
            if (value instanceof Number) {
                return ((Number) value).intValue() != 0;
            }
            if (value instanceof String) {
                return Boolean.parseBoolean((String) value);
            }
            return defaultValue;
        }

        public int getInt(String key, int defaultValue) {
            Object value = mValues.get(key);
            if (value instanceof Number) {
                return ((Number) value).intValue();
            }
            if (value instanceof String) {
                try {
                    return Integer.parseInt((String) value);
                } catch (NumberFormatException ignored) {
                }
            }
            return defaultValue;
        }

        public long getLong(String key, long defaultValue) {
            Object value = mValues.get(key);
            if (value instanceof Number) {
                return ((Number) value).longValue();
            }
            if (value instanceof String) {
                try {
                    return Long.parseLong((String) value);
                } catch (NumberFormatException ignored) {
                }
            }
            return defaultValue;
        }

        public float getFloat(String key, float defaultValue) {
            Object value = mValues.get(key);
            if (value instanceof Number) {
                return ((Number) value).floatValue();
            }
            if (value instanceof String) {
                try {
                    return Float.parseFloat((String) value);
                } catch (NumberFormatException ignored) {
                }
            }
            return defaultValue;
        }

        public String getString(String key, String defaultValue) {
            Object value = mValues.get(key);
            return value == null ? defaultValue : String.valueOf(value);
        }

        public Set<String> getStringSet(String key, Set<String> defaultValue) {
            Object value = mValues.get(key);
            if (value instanceof Collection) {
                Set<String> result = new HashSet<>();
                for (Object item : (Collection<?>) value) {
                    result.add(String.valueOf(item));
                }
                return Collections.unmodifiableSet(result);
            }
            return defaultValue;
        }

        public boolean contains(String key) {
            return mValues.containsKey(key);
        }

        public boolean isEmpty() {
            return mValues.isEmpty();
        }

        public Map<String, Object> asMap() {
            return mValues;
        }

        /** 设置页展示用：按 key 排序的 "key = value" 文本。 */
        public String dump() {
            if (mValues.isEmpty()) {
                return "（暂无已保存配置）";
            }
            StringBuilder builder = new StringBuilder();
            for (Map.Entry<String, Object> entry : new TreeMap<>(mValues).entrySet()) {
                builder.append(entry.getKey()).append(" = ").append(entry.getValue()).append('\n');
            }
            return builder.toString().trim();
        }
    }
}
