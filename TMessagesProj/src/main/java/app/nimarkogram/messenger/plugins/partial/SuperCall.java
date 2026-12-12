/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

final class SuperCall {
    private SuperCall() {}

    static Method resolve(Class<?> caller, Class<?> symbolicOwner, String name,
                          Class<?>[] params, Class<?> result) throws ReflectiveOperationException {
        Class<?> parent = caller.getSuperclass();
        if (parent == null || caller.getClassLoader() != SuperCall.class.getClassLoader()
                || symbolicOwner.isInterface() || !symbolicOwner.isAssignableFrom(parent)) {
            throw new UnsupportedOperationException("Unsupported super owner " + symbolicOwner);
        }
        Method symbolic = lookup(symbolicOwner, name, params, result);
        Method target = parent == symbolicOwner ? symbolic : lookup(parent, name, params, result);
        if (!visible(caller, symbolic) || !visible(caller, target) || Modifier.isAbstract(target.getModifiers())) {
            throw new UnsupportedOperationException("Unsupported super method " + target);
        }
        dispatch(target, null, null);
        return target;
    }

    private static Method lookup(Class<?> owner, String name, Class<?>[] params, Class<?> result)
            throws NoSuchMethodException {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Method method = c.getDeclaredMethod(name, params);
                if (method.getReturnType() == result) return method;
            } catch (NoSuchMethodException absent) {
                continue;
            }
            for (Method method : c.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getReturnType() == result
                        && Arrays.equals(method.getParameterTypes(), params)) return method;
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name);
    }

    private static boolean visible(Class<?> caller, Method method) {
        int flags = method.getModifiers();
        if (Modifier.isStatic(flags) || Modifier.isPrivate(flags)) return false;
        if (Modifier.isPublic(flags) || Modifier.isProtected(flags)) return true;
        Class<?> owner = method.getDeclaringClass();
        String a = caller.getName(), b = owner.getName();
        int end = a.lastIndexOf('.');
        return caller.getClassLoader() == owner.getClassLoader() && end == b.lastIndexOf('.')
                && a.regionMatches(0, b, 0, end + 1);
    }

    static Object invoke(Method method, Object receiver, Object[] args) throws Throwable {
        if (receiver == null || args == null) throw new NullPointerException();
        return dispatch(method, receiver, args);
    }

    private static byte kind(Class<?> type) {
        if (!type.isPrimitive()) return 'L';
        if (type == boolean.class) return 'Z';
        if (type == long.class) return 'J';
        return (byte) Character.toUpperCase(type.getName().charAt(0));
    }

    private static Object[] checked(Method method, Object receiver, Object[] args) {
        Class<?> owner = method.getDeclaringClass();
        int flags = method.getModifiers();
        if (owner.isInterface() || Modifier.isPrivate(flags) || Modifier.isStatic(flags)
                || Modifier.isAbstract(flags) || !owner.isInstance(receiver)) {
            throw new IllegalArgumentException("Invalid super receiver or method");
        }
        Class<?>[] params = method.getParameterTypes();
        if (args.length != params.length || args.length > 254) throw new IllegalArgumentException("Wrong argument count");
        byte[] kinds = new byte[params.length + 1];
        Object[] values = new Object[params.length + 2];
        values[0] = owner;
        values[1] = kinds;
        kinds[0] = kind(method.getReturnType());
        for (int i = 0; i < params.length; i++) {
            kinds[i + 1] = kind(params[i]);
            values[i + 2] = PartialBody.coerce(params[i], args[i]);
        }
        return values;
    }

    private static native Object dispatch(Method method, Object receiver, Object[] args);
}
