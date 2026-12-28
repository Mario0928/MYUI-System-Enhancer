package com.mario.myuienhance.hooks;

import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.libxposed.api.XposedInterface;

public final class HookBridge {
    private static final String TAG = "MYUIEnhance";
    private static XposedInterface framework;

    private HookBridge() {}

    public static void initialize(XposedInterface runtime) {
        framework = runtime;
    }

    public static XposedInterface framework() {
        return framework;
    }

    public static void hook(Executable executable, HookCallback callback) {
        framework.hook(executable)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(chain -> dispatch(chain, callback));
    }

    static Object dispatch(XposedInterface.Chain chain, HookCallback callback) throws Throwable {
        Object[] originalArgs = chain.getArgs().toArray();
        HookCallback.MethodHookParam invocation = new HookCallback.MethodHookParam(
                chain.getExecutable(), chain.getThisObject(), originalArgs.clone());
        try {
            callback.beforeHookedMethod(invocation);
        } catch (Throwable failure) {
            log(failure);
            invocation.skipProceed = false;
            invocation.result = null;
            invocation.throwable = null;
            System.arraycopy(originalArgs, 0, invocation.args, 0, originalArgs.length);
        }
        if (!invocation.skipProceed) {
            try {
                invocation.result = chain.proceed(invocation.args);
            } catch (Throwable failure) {
                invocation.throwable = failure;
            }
        }
        Object resultBeforeAfter = invocation.result;
        Throwable throwableBeforeAfter = invocation.throwable;
        try {
            callback.afterHookedMethod(invocation);
        } catch (Throwable failure) {
            log(failure);
            invocation.result = resultBeforeAfter;
            invocation.throwable = throwableBeforeAfter;
        }
        if (invocation.throwable != null) throw invocation.throwable;
        return invocation.result;
    }

    public static void hookAllMethods(Class<?> owner, String name, HookCallback callback) {
        for (Method method : owner.getDeclaredMethods()) {
            if (method.getName().equals(name) && !Modifier.isAbstract(method.getModifiers())) {
                hook(method, callback);
            }
        }
    }

    public static void hookAllConstructors(Class<?> owner, HookCallback callback) {
        for (Constructor<?> constructor : owner.getDeclaredConstructors()) {
            hook(constructor, callback);
        }
    }

    public static Object invokeOriginalMethod(Executable executable, Object receiver, Object[] args)
            throws Throwable {
        if (!(executable instanceof Method method)) {
            throw new IllegalArgumentException("Expected a method: " + executable);
        }
        return framework.getInvoker(method)
                .setType(XposedInterface.Invoker.Type.ORIGIN)
                .invoke(receiver, args);
    }

    public static void log(String message) {
        if (framework != null) framework.log(Log.INFO, TAG, message);
    }

    public static void log(Throwable failure) {
        if (framework != null) framework.log(Log.ERROR, TAG, "Hook failed", failure);
    }
}
