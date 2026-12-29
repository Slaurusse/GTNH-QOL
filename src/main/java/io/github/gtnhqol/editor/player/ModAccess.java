package io.github.gtnhqol.editor.player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Optional mod APIs keep their Java names in both MCP and production. */
final class ModAccess {

    private ModAccess() {}

    static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static Object call(Object target, String name, Object... args) {
        Class<?> owner = target instanceof Class<?> ? (Class<?>) target : target.getClass();
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && matches(method.getParameterTypes(), args))
                try {
                    return method.invoke(target instanceof Class<?> ? null : target, args);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(owner.getName() + "." + name, e);
                }
        }
        throw new IllegalStateException("Missing method " + owner.getName() + "." + name);
    }

    static Object field(Object target, String name) {
        try {
            return (target instanceof Class<?> ? (Class<?>) target : target.getClass())
                    .getField(name)
                    .get(target instanceof Class<?> ? null : target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static Object create(String name, Object... args) {
        for (Constructor<?> ctor : type(name).getDeclaredConstructors()) {
            if (matches(ctor.getParameterTypes(), args))
                try {
                    ctor.setAccessible(true);
                    return ctor.newInstance(args);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(name, e);
                }
        }
        throw new IllegalStateException("Missing constructor " + name);
    }

    private static boolean matches(Class<?>[] parameters, Object[] args) {
        if (parameters.length != args.length) return false;
        for (int i = 0; i < args.length; i++) {
            Class<?> parameter = parameters[i];
            if (parameter == int.class) parameter = Integer.class;
            if (parameter == boolean.class) parameter = Boolean.class;
            if (args[i] != null && !parameter.isInstance(args[i])) return false;
            if (args[i] == null && parameters[i].isPrimitive()) return false;
        }
        return true;
    }
}
