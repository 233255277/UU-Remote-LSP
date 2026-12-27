package com.dsh.uuremote.lsp;

import android.util.Log;

/**
 * 统一日志：libxposed 入口把 Sink 接到 XposedInterface.log（LSPosed 日志里过滤 tag "UULsp"），
 * 未接入时退回 logcat。业务 Hook 里直接用 ModuleLog.i/w/e 即可。
 */
public final class ModuleLog {

    public static final String TAG = "UULsp";

    /** 日志输出端；由 XposedRuntime 在目标进程中 attach。 */
    public interface Sink {
        void log(int priority, String message, Throwable error);
    }

    private static volatile Sink sSink;

    private ModuleLog() {
    }

    public static void attach(Sink sink) {
        sSink = sink;
    }

    public static void i(String message) {
        write(Log.INFO, message, null);
    }

    public static void w(String message) {
        write(Log.WARN, message, null);
    }

    public static void e(String message) {
        write(Log.ERROR, message, null);
    }

    public static void e(String message, Throwable error) {
        write(Log.ERROR, message, error);
    }

    private static void write(int priority, String message, Throwable error) {
        try {
            Sink sink = sSink;
            if (sink != null) {
                sink.log(priority, message, error);
            } else {
                String line = error == null ? message : message + "\n" + Log.getStackTraceString(error);
                Log.println(priority, TAG, line);
            }
        } catch (Throwable ignored) {
            // 日志失败绝不影响业务
        }
    }
}
