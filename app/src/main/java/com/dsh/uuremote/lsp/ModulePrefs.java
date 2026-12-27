package com.dsh.uuremote.lsp;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 配置快照（模块 App 的设置页与 Hook 进程共用常量/类型；本类不引用 Xposed 或 Android 服务类）。
 *
 * 配置读写通道：
 *  - 模块 App：RemotePrefsClient -> XposedService.getRemotePreferences("uu_lsp_prefs")；
 *  - Hook 进程：TargetPrefs -> XposedInterface.getRemotePreferences("uu_lsp_prefs")。
 */
public final class ModulePrefs {

    private ModulePrefs() {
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
