package com.mario.myuienhance.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;

public final class HookReflection {
    private static final Map<Class<?>, Class<?>> BOXED = Map.of(
            boolean.class, Boolean.class, byte.class, Byte.class, char.class, Character.class,
            short.class, Short.class, int.class, Integer.class, long.class, Long.class,
            float.class, Float.class, double.class, Double.class);

    private HookReflection() {}

    public static Class<?> findClass(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException(name, e);
        }
    }

    public static Class<?> findClassIfExists(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    public static void findAndHookMethod(String owner, ClassLoader loader, String name, Object... signature) {
        findAndHookMethod(findClass(owner, loader), name, signature);
    }

    public static void findAndHookMethod(Class<?> owner, String name, Object... signature) {
        Class<?>[] types = new Class<?>[signature.length - 1];
        for (int i = 0; i < types.length; i++) {
            Object type = signature[i];
            types[i] = type instanceof Class<?> cls ? cls : findClass((String) type, owner.getClassLoader());
        }
        try {
            HookBridge.hook(owner.getDeclaredMethod(name, types), (HookCallback) signature[types.length]);
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(owner.getName() + "." + name, e);
        }
    }

    public static Object callMethod(Object receiver, String name, Object... args) {
        return invoke(receiver.getClass(), receiver, name, args);
    }

    public static Object callStaticMethod(Class<?> owner, String name, Object... args) {
        return invoke(owner, null, name, args);
    }

    private static Object invoke(Class<?> owner, Object receiver, String name, Object[] args) {
        Method best = null;
        int bestCost = Integer.MAX_VALUE;
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!name.equals(method.getName()) || method.getParameterCount() != args.length
                        || (receiver == null && !Modifier.isStatic(method.getModifiers()))) continue;
                Class<?>[] parameters = method.getParameterTypes();
                int cost = 0;
                for (int i = 0; i < parameters.length; i++) {
                    cost += conversionCost(parameters[i], args[i]);
                }
                if (cost < bestCost && cost < 1000) {
                    best = method;
                    bestCost = cost;
                }
            }
            if (bestCost == 0) break;
        }
        if (best == null) throw new IllegalArgumentException(owner.getName() + "." + name);
        try {
            best.setAccessible(true);
            return best.invoke(receiver, args);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int conversionCost(Class<?> parameter, Object argument) {
        if (argument == null) return parameter.isPrimitive() ? 1000 : 100;
        Class<?> actual = argument.getClass();
        if (parameter == actual) return 0;
        if (!parameter.isPrimitive()) {
            if (!parameter.isAssignableFrom(actual)) return 1000;
            int distance = 1;
            for (Class<?> parent = actual.getSuperclass(); parent != null; parent = parent.getSuperclass()) {
                if (parent == parameter) return distance * 2;
                distance++;
            }
            return 3;
        }
        if (BOXED.get(parameter) == actual) return 1;
        if (parameter == char.class) return 1000;
        int from = numericRank(actual);
        int to = numericRank(BOXED.get(parameter));
        return from >= 0 && to > from ? 5 + to - from : 1000;
    }

    private static int numericRank(Class<?> type) {
        if (type == Byte.class) return 0;
        if (type == Short.class) return 1;
        if (type == Character.class) return 2;
        if (type == Integer.class) return 3;
        if (type == Long.class) return 4;
        if (type == Float.class) return 5;
        return type == Double.class ? 6 : -1;
    }

    private static Field field(Class<?> owner, String name) {
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            try {
                Field member = type.getDeclaredField(name);
                member.setAccessible(true);
                return member;
            } catch (NoSuchFieldException ignored) {
                // Search the superclass.
            }
        }
        throw new IllegalArgumentException(owner.getName() + "." + name);
    }

    public static Object getObjectField(Object receiver, String name) {
        return getField(receiver.getClass(), receiver, name);
    }

    public static Object getStaticObjectField(Class<?> owner, String name) {
        return getField(owner, null, name);
    }

    private static Object getField(Class<?> owner, Object receiver, String name) {
        try {
            return field(owner, name).get(receiver);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    public static long getLongField(Object receiver, String name) {
        try {
            return field(receiver.getClass(), name).getLong(receiver);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void setLongField(Object receiver, String name, long value) {
        try {
            field(receiver.getClass(), name).setLong(receiver, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void setBooleanField(Object receiver, String name, boolean value) {
        try {
            field(receiver.getClass(), name).setBoolean(receiver, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
