package com.dsh.uuremote.lsp;

import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

/** 等 UU 自己识别出当前会话的线路，再决定是否默认启用安全中转。 */
final class RelayHooks {
    private static final String STATS = "com.remote.streamer.StatsInfo";
    private static final String PEER = "com.remote.streamer.controller.PeerConnectionState";
    private static final String[][] PRESENTERS = {
            {"X9.Z", "J0"}, {"Z9.Z", "J0"}, {"g9.b0", "W"}, {"h9.Y", "W"}
    };

    // 所有映射及会话状态均在 ROOMS 锁下访问。值不能强引用对应的弱键。
    private static final WeakHashMap<Object, Room> ROOMS = new WeakHashMap<>();
    private static final WeakHashMap<Object, Session> SESSIONS = new WeakHashMap<>();

    private RelayHooks() {}

    static void install(ClassLoader loader) {
        Set<Class<?>> installed = new HashSet<>();
        for (String[] entry : PRESENTERS) {
            Class<?> type = HookUtil.findClass(loader, entry[0]);
            if (type == null) continue;
            try {
                Method setter = type.getDeclaredMethod(entry[1], boolean.class);
                if (setter.getReturnType() != boolean.class || Modifier.isStatic(setter.getModifiers())) continue;
                setter.setAccessible(true);
                Method getter = findRoomGetter(type);
                Class<?> controller = getter.getReturnType();
                if (!installed.contains(controller)) {
                    installStats(controller, loader);
                    installed.add(controller);
                }
                bindPresenter(getter, setter);
                ModuleLog.i("已挂钩按线路自动中转: " + type.getName() + "#" + getter.getName());
            } catch (Throwable error) {
                ModuleLog.e("无法确认线路，不自动中转: " + type.getName(), error);
            }
        }
    }

    // 4.53.1: Z9.Z.S() / h9.Y.B() 均返回同一类控制器 wc.n，各窗口对应不同实例。
    private static Method findRoomGetter(Class<?> type) throws NoSuchMethodException {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getParameterCount() != 0 || Modifier.isStatic(method.getModifiers())) continue;
            Class<?> result = method.getReturnType();
            if (result.isPrimitive() || result.isInterface()) continue;
            for (Method callback : result.getDeclaredMethods()) {
                if (callback.getName().equals("onQosStats") && callback.getParameterCount() == 1
                        && callback.getParameterTypes()[0].getName().equals(STATS)) {
                    return method;
                }
            }
        }
        throw new NoSuchMethodException(type.getName() + ": 未找到线路统计控制器");
    }

    private static void bindPresenter(Method getter, Method setter) {
        XposedRuntime.hookMethod(setter, new HookCallback() {
            @Override protected void beforeHookedMethod(HookParam param) {
                // 手动操作、原生重放和模块自身的调用均结束本次默认设置。
                synchronized (ROOMS) {
                    SESSIONS.computeIfAbsent(param.thisObject, key -> new Session()).finished = true;
                }
            }
        });
        XposedRuntime.hookMethod(getter, new HookCallback() {
            @Override protected void afterHookedMethod(HookParam param) {
                Object controller = param.getResult();
                if (controller == null) return;
                synchronized (ROOMS) {
                    Room room = ROOMS.computeIfAbsent(controller, key -> new Room());
                    if (room.presenter.get() == param.thisObject) return;
                    room.presenter = new WeakReference<>(param.thisObject);
                    room.setter = setter;
                    room.session = SESSIONS.computeIfAbsent(param.thisObject, key -> new Session());
                    room.pending = false;
                }
            }
        });
    }

    private static void installStats(Class<?> controller, ClassLoader loader) throws Exception {
        Class<?> stats = Class.forName(STATS, false, loader);
        Method isLan = stats.getMethod("isLanConnection");
        Method candidate = stats.getMethod("getCandidateType");
        Method qos = controller.getDeclaredMethod("onQosStats", stats);
        Method connection = controller.getDeclaredMethod("onConnectionState",
                Class.forName(PEER, false, loader),
                Class.forName("com.remote.streamer.controller.PeerUnavailableReason", false, loader));
        Handler main = new Handler(Looper.getMainLooper());
        XposedRuntime.hookMethod(connection, new HookCallback() {
            @Override protected void beforeHookedMethod(HookParam param) {
                synchronized (ROOMS) {
                    Room room = ROOMS.computeIfAbsent(param.thisObject, key -> new Room());
                    room.connected = "kPeerConnected".equals(HookUtil.enumName(param.args[0]));
                    if (!room.connected) room.pending = false;
                }
            }
        });
        XposedRuntime.hookMethod(qos, new HookCallback() {
            @Override protected void afterHookedMethod(HookParam param) {
                Object info = param.args[0];
                synchronized (ROOMS) {
                    Room room = ROOMS.get(param.thisObject);
                    if (room == null || !room.connected || room.session == null || room.session.finished) return;
                    try {
                        if (info == null || !Boolean.FALSE.equals(isLan.invoke(info))
                                || !knownCandidate((String) candidate.invoke(info))) {
                            room.pending = false;
                            return;
                        }
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        room.pending = false;
                        room.session.finished = true;
                        ModuleLog.e("无法读取线路，本次不自动中转", error);
                        return;
                    }
                    if (room.pending || !HookUtil.feature(ModuleInfo.KEY_SAFE_RELAY)) return;
                    room.pending = main.post(() -> enable(room));
                }
            }
        });
    }

    private static boolean knownCandidate(String candidate) {
        if (candidate == null) return false;
        String value = candidate.trim();
        return !value.isEmpty() && !"unknown".equalsIgnoreCase(value) && !"NaN".equalsIgnoreCase(value);
    }

    private static void enable(Room room) {
        Object presenter;
        Method setter;
        synchronized (ROOMS) {
            // 主线程排队期间可能已切到局域网、断开、换会话或被用户手动切换。
            if (!room.pending) return;
            room.pending = false;
            presenter = room.presenter.get();
            if (presenter == null || room.session.finished || !HookUtil.feature(ModuleInfo.KEY_SAFE_RELAY)) return;
            room.session.finished = true;
            setter = room.setter;
        }
        try {
            ModuleLog.i("非局域网连接，默认开启安全中转: " + setter.invoke(presenter, true));
        } catch (Throwable error) {
            ModuleLog.e("安全中转自动开启失败", error);
        }
    }

    private static final class Room {
        WeakReference<Object> presenter = new WeakReference<>(null);
        Method setter;
        Session session;
        boolean connected;
        boolean pending;
    }

    private static final class Session {
        boolean finished;
    }
}
