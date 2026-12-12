/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.function.Predicate;

public final class PartialBody {
    enum Kind { CALL, READ, WRITE, STRING, RETURN, SUPER, INITIALIZE, CONSTRUCT }

    interface Interceptor {
        Object invoke(Chain chain) throws Throwable;
    }

    static final class Entry {
        final Kind kind;
        final Object member;
        final int occurrence, priority;
        volatile Interceptor callback;

        Entry(Kind kind, Object member, int occurrence, int priority, Interceptor callback) {
            if (occurrence < -1 || callback == null) throw new IllegalArgumentException("Invalid partial hook");
            this.kind = kind;
            this.member = member;
            this.occurrence = occurrence;
            this.priority = priority;
            this.callback = callback;
        }
    }

    static final class Site {
        final Kind kind;
        final Object member;
        final Class<?> result;
        final Class<?>[] params;
        final boolean receiver;
        final Entry[] hooks;

        Site(Kind kind, Object member, Class<?> returnType, List<Entry> hooks) {
            this.kind = kind;
            this.member = member;
            this.hooks = hooks.toArray(new Entry[0]);
            if (member instanceof Method) {
                Method method = (Method) member;
                receiver = !Modifier.isStatic(method.getModifiers());
                params = method.getParameterTypes();
                result = method.getReturnType();
                method.setAccessible(true);
            } else if (kind == Kind.INITIALIZE) {
                receiver = false;
                params = new Class<?>[0];
                result = void.class;
            } else if (kind == Kind.CONSTRUCT) {
                Constructor<?> constructor = (Constructor<?>) member;
                receiver = false;
                params = constructor.getParameterTypes();
                result = constructor.getDeclaringClass();
                constructor.setAccessible(true);
            } else if (member instanceof Field) {
                Field field = (Field) member;
                receiver = !Modifier.isStatic(field.getModifiers());
                params = kind == Kind.WRITE ? new Class<?>[]{field.getType()} : new Class<?>[0];
                result = kind == Kind.WRITE ? void.class : field.getType();
                field.setAccessible(true);
            } else {
                receiver = false;
                result = kind == Kind.STRING ? String.class : returnType;
                params = new Class<?>[]{result};
            }
        }

        Object run(int index, Object caller, Object target, Object[] args) throws Throwable {
            for (int i = index; i < hooks.length; i++) {
                Interceptor action = hooks[i].callback;
                if (action == null) continue;
                Chain chain = new Chain(this, i + 1, caller, target, args);
                try {
                    Object value = action.invoke(chain);
                    if (chain.failure != null) throw chain.failure;
                    return coerce(result, value);
                } finally {
                    chain.close();
                }
            }
            switch (kind) {
                case INITIALIZE:
                    Class<?> type = (Class<?>) member;
                    Class.forName(type.getName(), true, type.getClassLoader());
                    return null;
                case CONSTRUCT:
                    try {
                        return ((Constructor<?>) member).newInstance(args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                case SUPER:
                    if (target == null || target != caller) {
                        throw new IllegalArgumentException("Invalid parent call receiver");
                    }
                    return SuperCall.invoke((Method) member, target, args);
                case CALL:
                    return call((Method) member, target, args);
                case READ:
                    return ((Field) member).get(target);
                case WRITE:
                    ((Field) member).set(target, args[0]);
                    return null;
                default:
                    return args[0];
            }
        }
    }

    public static final class Chain {
        private Site site;
        private final int index;
        private Object caller, receiver;
        private Object[] args;
        private Thread thread = Thread.currentThread();
        private Predicate<Object[]> validator;
        private boolean called;
        private boolean running;
        private Object value;
        private Throwable failure;

        private Chain(Site site, int index, Object caller, Object receiver, Object[] args) {
            this.site = site;
            this.index = index;
            this.caller = caller;
            this.receiver = receiver;
            this.args = args;
        }

        void validateWith(Predicate<Object[]> validator) {
            this.validator = validator;
        }

        boolean failed() { return failure != null; }

        private void close() {
            thread = null;
            site = null;
            caller = receiver = value = null;
            args = null;
            failure = null;
            validator = null;
        }

        private void check() {
            if (thread != Thread.currentThread()) {
                throw new IllegalStateException("Partial chain outside its callback");
            }
        }

        public Object getThisObject() { check(); return receiver; }
        public Object getCaller() { check(); return caller; }
        public Object[] getArgs() { check(); return args.clone(); }
        public Object arg(int i) { check(); return args[i]; }
        public int size() { check(); return args.length; }
        public Class<?> resultType() { check(); return site.result; }
        public Class<?> parameterType(int i) { check(); return site.params[i]; }

        public Object proceed() throws Throwable {
            return proceedWith(args);
        }

        public Object proceedWith(Object[] next) throws Throwable {
            check();
            if (running || failure != null) throw new IllegalStateException("Cannot resume this instruction");
            running = true;
            try {
                return advance(next);
            } finally {
                running = false;
            }
        }

        private Object advance(Object[] next) throws Throwable {
            if (next.length != args.length) throw new IllegalArgumentException("Wrong argument count");
            Object[] values = next == args ? args : next.clone();
            if (values != args) {
                if (validator != null && !validator.test(values)) {
                    throw new IllegalArgumentException("Invalid partial hook arguments");
                }
                for (int i = 0; i < values.length; i++) values[i] = coerce(site.params[i], values[i]);
            }
            called = true;
            try {
                value = site.run(index, caller, receiver, values);
                return value;
            } catch (Throwable t) {
                failure = t;
                throw t;
            }
        }

        public void throwToCaller(Throwable throwable) {
            check();
            if (throwable == null) throw new NullPointerException("throwable");
            failure = throwable;
        }

        Object fallback() throws Throwable {
            if (failure != null) throw failure;
            return called ? value : proceed();
        }
    }

    static Class<?> box(Class<?> type) {
        if (type == boolean.class) return Boolean.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        if (type == short.class) return Short.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == float.class) return Float.class;
        if (type == double.class) return Double.class;
        return type;
    }

    static Object coerce(Class<?> type, Object value) {
        if (type == void.class) return null;
        if (type.isPrimitive() && value == null) throw new IllegalArgumentException("Null primitive");
        return box(type).cast(value);
    }

    private static final Object[] EMPTY = new Object[0];
    private static final ThreadLocal<Frame> ACTIVE = new ThreadLocal<>();
    private static final class Frame {
        final PartialBody body;
        final Object caller;
        Frame(PartialBody body, Object caller) { this.body = body; this.caller = caller; }
    }

    private final Site[] sites;
    private final Method body;
    private final boolean isStatic;

    PartialBody(Method body, boolean isStatic, List<Site> sites) {
        this.body = body;
        this.isStatic = isStatic;
        this.sites = sites.toArray(new Site[0]);
    }

    public static Object dispatch(int id, Object receiver, Object[] args) throws Throwable {
        Frame frame = ACTIVE.get();
        if (frame == null) throw new IllegalStateException("No partial method in progress");
        Site site = frame.body.sites[id];
        return site.run(0, frame.caller, receiver, args == null ? EMPTY : args);
    }

    private static Object call(Method method, Object target, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    public Object invoke(Object caller, Object[] args) throws Throwable {
        Object[] actual = args;
        if (!isStatic) {
            actual = new Object[args.length + 1];
            actual[0] = caller;
            System.arraycopy(args, 0, actual, 1, args.length);
        }
        Frame previous = ACTIVE.get();
        ACTIVE.set(new Frame(this, caller));
        try {
            try {
                return body.invoke(null, actual);
            } catch (InvocationTargetException thrown) {
                throw thrown.getCause();
            } catch (IllegalArgumentException mismatch) {
                Class<?> result = body.getReturnType();
                if (result == void.class || !result.isPrimitive()) return null;
                return java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(result, 1), 0);
            }
        } finally {
            if (previous != null) ACTIVE.set(previous);
            else ACTIVE.remove();
        }
    }
}
