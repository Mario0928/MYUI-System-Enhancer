package com.mario.myuienhance.hooks;

import java.lang.reflect.Executable;
import java.util.HashMap;
import java.util.Map;

public abstract class HookCallback {
    protected void beforeHookedMethod(MethodHookParam invocation) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam invocation) throws Throwable {}

    public static final class MethodHookParam {
        public final Executable method;
        public final Object thisObject;
        public final Object[] args;

        private Map<String, Object> extras;
        Object result;
        Throwable throwable;
        boolean skipProceed;

        MethodHookParam(Executable method, Object receiver, Object[] arguments) {
            this.method = method;
            this.thisObject = receiver;
            this.args = arguments;
        }

        public Object getResult() {
            return result;
        }

        public Throwable getThrowable() {
            return throwable;
        }

        public void setResult(Object value) {
            this.result = value;
            this.throwable = null;
            this.skipProceed = true;
        }

        public void setObjectExtra(String key, Object value) {
            if (extras == null) extras = new HashMap<>();
            extras.put(key, value);
        }

        public Object getObjectExtra(String key) {
            return extras == null ? null : extras.get(key);
        }
    }
}
