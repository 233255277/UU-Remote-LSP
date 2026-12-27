package com.dsh.uuremote.lsp;

import java.lang.reflect.Executable;

/**
 * libxposed API 102 下的 Hook 参数容器，语义对齐旧版 XC_MethodHook.MethodHookParam 中本模块
 * 实际用到的部分：
 *  - args 可直接改写（before 中修改后会传给原方法）；
 *  - setResult 在 before 中使原方法跳过，在 after 中覆盖返回值；
 *  - thisObject 对实例方法/构造器有效（构造器在 proceed 后补齐）。
 */
final class HookParam {

    public final Executable method;
    public Object thisObject;
    public Object[] args;

    private boolean resultSet;
    private Object result;
    private boolean throwableSet;
    private Throwable throwable;

    HookParam(Executable method, Object thisObject, Object[] args) {
        this.method = method;
        this.thisObject = thisObject;
        this.args = args;
    }

    public Object getResult() {
        return result;
    }

    public void setResult(Object value) {
        this.result = value;
        this.resultSet = true;
        this.throwable = null;
        this.throwableSet = false;
    }

    public boolean hasResult() {
        return resultSet;
    }

    public Throwable getThrowable() {
        return throwable;
    }

    public void setThrowable(Throwable error) {
        this.throwable = error;
        this.throwableSet = true;
        this.result = null;
        this.resultSet = false;
    }

    public boolean hasThrowable() {
        return throwableSet;
    }

    void setResultInternal(Object value) {
        this.result = value;
        this.resultSet = true;
    }

    void setThrowableInternal(Throwable error) {
        this.throwable = error;
        this.throwableSet = true;
    }
}
