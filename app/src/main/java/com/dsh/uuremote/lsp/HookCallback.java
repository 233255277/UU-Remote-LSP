package com.dsh.uuremote.lsp;

/** libxposed API 102 下的 before/after 回调，替代旧版 XC_MethodHook。 */
abstract class HookCallback {

    protected void beforeHookedMethod(HookParam param) {
    }

    protected void afterHookedMethod(HookParam param) {
    }
}
