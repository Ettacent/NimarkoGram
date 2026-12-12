/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import android.os.Build;
import com.android.dx.TypeId;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.builder.BuilderInstruction;
import org.jf.dexlib2.builder.MutableMethodImplementation;
import org.jf.dexlib2.builder.instruction.BuilderInstruction11x;
import org.jf.dexlib2.builder.instruction.BuilderInstruction35c;
import org.jf.dexlib2.builder.instruction.BuilderInstruction3rc;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.MethodImplementation;
import org.jf.dexlib2.iface.instruction.*;
import org.jf.dexlib2.iface.reference.*;
import org.jf.dexlib2.immutable.*;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import static app.nimarkogram.messenger.plugins.partial.PartialBody.*;

final class BodyCompiler {
    private static final AtomicLong NEXT = new AtomicLong();
    private final String name = "app.nimarkogram.generated.Body" + NEXT.incrementAndGet();
    private final String descriptor = "L" + name.replace('.', '/') + ";";
    private final SiteEmitter emitter = new SiteEmitter("L" + name.replace('.', '/') + "Sites;");
    private final Method source;
    private final List<Entry> entries;
    private final List<Site> sites = new ArrayList<>();
    private final Map<Reference, Member> members = new HashMap<>();
    private final Map<Kind, Map<Object, MethodReference>> accessors = new HashMap<>();
    private final MutableMethodImplementation code;
    private final List<BuilderInstruction> original;
    private final int[] matched;
    private final ClassLoader loader;

    BodyCompiler(Method source, MethodImplementation impl, List<Entry> entries) {
        this.source = source;
        this.loader = source.getDeclaringClass().getClassLoader();
        this.entries = new ArrayList<>(entries);
        this.entries.sort((a, b) -> Integer.compare(b.priority, a.priority));
        matched = new int[entries.size()];
        code = new MutableMethodImplementation(new ImmutableMethodImplementation(
                impl.getRegisterCount(), impl.getInstructions(), impl.getTryBlocks(), Collections.emptyList()));
        original = new ArrayList<>(code.getInstructions());
    }

    private Class<?> type(String desc) throws ClassNotFoundException {
        switch (desc) {
            case "I": return int.class;
            case "B": return byte.class;
            case "S": return short.class;
            case "C": return char.class;
            case "J": return long.class;
            case "D": return double.class;
            case "F": return float.class;
            case "Z": return boolean.class;
            case "V": return void.class;
            default:
                String binary = desc.startsWith("[") ? desc : desc.substring(1, desc.length() - 1);
                return Class.forName(binary.replace('/', '.'), false, loader);
        }
    }

    private Member resolve(Reference ref) throws ReflectiveOperationException {
        Member cached = members.get(ref);
        if (cached != null) return cached;
        Member found;
        if (ref instanceof MethodReference) {
            MethodReference mr = (MethodReference) ref;
            Class<?> cls = type(mr.getDefiningClass());
            List<? extends CharSequence> types = mr.getParameterTypes();
            Class<?>[] params = new Class<?>[types.size()];
            for (int i = 0; i < params.length; i++) params[i] = type(types.get(i).toString());
            if ("<init>".equals(mr.getName())) {
                found = cls.getDeclaredConstructor(params);
            } else {
                Method method = null;
                for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
                    try {
                        method = c.getDeclaredMethod(mr.getName(), params);
                        break;
                    } catch (NoSuchMethodException ignored) {}
                }
                if (method == null) method = cls.getMethod(mr.getName(), params);
                if (!TypeId.get(method.getReturnType()).getName().equals(mr.getReturnType())) {
                    throw new IllegalArgumentException("Ambiguous bridge method " + mr);
                }
                found = method;
            }
        } else {
            FieldReference fr = (FieldReference) ref;
            Class<?> cls = type(fr.getDefiningClass());
            Field field = null;
            while (cls != null) {
                try {
                    field = cls.getDeclaredField(fr.getName());
                    if (TypeId.get(field.getType()).getName().equals(fr.getType())) break;
                    field = null;
                } catch (NoSuchFieldException ignored) {}
                cls = cls.getSuperclass();
            }
            if (field == null) field = type(fr.getDefiningClass()).getField(fr.getName());
            found = field;
        }
        members.put(ref, found);
        return found;
    }

    static boolean accessible(Class<?> cls) {
        while (cls.isArray()) cls = cls.getComponentType();
        return cls.isPrimitive() || Modifier.isPublic(cls.getModifiers());
    }

    static Class<?> exposedType(Class<?> cls) {
        if (cls.isArray() && !accessible(cls)) {
            return java.lang.reflect.Array.newInstance(exposedType(cls.getComponentType()), 0).getClass();
        }
        while (!accessible(cls)) {
            cls = cls.getSuperclass();
            if (cls == null) return Object.class;
        }
        return cls;
    }

    private static boolean hiddenParameter(Class<?>[] params) {
        for (Class<?> param : params) {
            if (!accessible(param)) return true;
        }
        return false;
    }

    private Method parentMethod(MethodReference ref) throws ReflectiveOperationException {
        Class<?>[] params = new Class<?>[ref.getParameterTypes().size()];
        for (int i = 0; i < params.length; i++) params[i] = type(ref.getParameterTypes().get(i).toString());
        return SuperCall.resolve(source.getDeclaringClass(), type(ref.getDefiningClass()), ref.getName(),
                params, type(ref.getReturnType()));
    }

    private AllocationPlan allocations() throws ReflectiveOperationException {
        Map<Integer, Constructor<?>> hidden = new HashMap<>();
        for (int i = 0; i < original.size(); i++) {
            BuilderInstruction op = original.get(i);
            if (op.getOpcode() != Opcode.INVOKE_DIRECT && op.getOpcode() != Opcode.INVOKE_DIRECT_RANGE) continue;
            MethodReference ref = (MethodReference) ((ReferenceInstruction) op).getReference();
            if (!"<init>".equals(ref.getName())) continue;
            Constructor<?> constructor = (Constructor<?>) resolve(ref);
            if (!Modifier.isPublic(constructor.getModifiers()) || !accessible(constructor.getDeclaringClass())
                    || hiddenParameter(constructor.getParameterTypes())) {
                hidden.put(i, constructor);
            }
        }
        return AllocationPlan.analyze(original, hidden, code.getTryBlocks());
    }

    private static boolean wide(Class<?> cls) {
        return cls == long.class || cls == double.class;
    }

    private static Opcode move(Class<?> type) {
        if (!type.isPrimitive()) return Opcode.MOVE_RESULT_OBJECT;
        return wide(type) ? Opcode.MOVE_RESULT_WIDE : Opcode.MOVE_RESULT;
    }

    private static BuilderInstruction invoke(MethodReference target, int... registers) {
        boolean range = registers.length > 5;
        for (int reg : registers) range |= reg > 15;
        if (range) {
            for (int i = 1; i < registers.length; ++i) {
                if (registers[i] != registers[0] + i) throw new IllegalArgumentException("Non-contiguous register range");
            }
            return new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, registers[0], registers.length, target);
        }
        int[] r = Arrays.copyOf(registers, 5);
        return new BuilderInstruction35c(Opcode.INVOKE_STATIC, registers.length, r[0], r[1], r[2], r[3], r[4], target);
    }

    private void replace(int at, BuilderInstruction insn, Kind kind, Object member, MethodReference stub) {
        if (kind == Kind.CALL || kind == Kind.SUPER) {
            if (insn instanceof RegisterRangeInstruction) {
                RegisterRangeInstruction r = (RegisterRangeInstruction) insn;
                code.replaceInstruction(at, new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE,
                        r.getStartRegister(), r.getRegisterCount(), stub));
            } else {
                FiveRegisterInstruction r = (FiveRegisterInstruction) insn;
                code.replaceInstruction(at, new BuilderInstruction35c(Opcode.INVOKE_STATIC, r.getRegisterCount(),
                        r.getRegisterC(), r.getRegisterD(), r.getRegisterE(), r.getRegisterF(), r.getRegisterG(), stub));
            }
            return;
        }
        int a = ((OneRegisterInstruction) insn).getRegisterA();
        boolean instance = (kind == Kind.READ || kind == Kind.WRITE) && insn instanceof TwoRegisterInstruction;
        int b = instance ? ((TwoRegisterInstruction) insn).getRegisterB() : -1;
        switch (kind) {
            case READ:
                code.replaceInstruction(at, instance ? invoke(stub, b) : invoke(stub));
                code.addInstruction(at + 1, new BuilderInstruction11x(move(((Field) member).getType()), a));
                break;
            case WRITE:
                boolean wide = wide(((Field) member).getType());
                code.replaceInstruction(at, instance
                        ? (wide ? invoke(stub, b, a, a + 1) : invoke(stub, b, a))
                        : (wide ? invoke(stub, a, a + 1) : invoke(stub, a)));
                break;
            case STRING:
                code.addInstruction(at + 1, invoke(stub, a));
                code.addInstruction(at + 2, new BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, a));
                break;
            case RETURN:
                code.replaceInstruction(at, wide(source.getReturnType()) ? invoke(stub, a, a + 1) : invoke(stub, a));
                code.addInstruction(at + 1, new BuilderInstruction11x(move(source.getReturnType()), a));
                code.addInstruction(at + 2, new BuilderInstruction11x(insn.getOpcode(), a));
                break;
            default: throw new AssertionError();
        }
    }

    private MethodReference bridge(Kind kind, Object target, List<Entry> hooks) {
        Map<Object, MethodReference> reusable = hooks.isEmpty()
                ? accessors.computeIfAbsent(kind, key -> new HashMap<>()) : null;
        MethodReference stub = reusable == null ? null : reusable.get(target);
        if (stub == null) {
            Site site = new Site(kind, target, source.getReturnType(), hooks);
            stub = emitter.emit(sites.size(), site);
            sites.add(site);
            if (reusable != null) reusable.put(target, stub);
        }
        return stub;
    }

    private void construct(int at, BuilderInstruction op, Constructor<?> constructor, int dest) {
        MethodReference stub = bridge(Kind.CONSTRUCT, constructor, Collections.emptyList());
        if (op instanceof RegisterRangeInstruction) {
            RegisterRangeInstruction r = (RegisterRangeInstruction) op;
            int words = r.getRegisterCount() - 1;
            code.replaceInstruction(at, words == 0 ? invoke(stub)
                    : new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, dest + 1, words, stub));
        } else {
            FiveRegisterInstruction r = (FiveRegisterInstruction) op;
            int[] args = {r.getRegisterD(), r.getRegisterE(), r.getRegisterF(), r.getRegisterG()};
            code.replaceInstruction(at, invoke(stub, Arrays.copyOf(args, r.getRegisterCount() - 1)));
        }
        code.addInstruction(at + 1, new BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, dest));
    }

    private void rewrite() throws ReflectiveOperationException {
        AllocationPlan plan = allocations();
        int added = 0;
        for (int i = 0; i < original.size(); i++) {
            int at = i + added;
            BuilderInstruction op = original.get(i);
            Constructor<?> allocation = plan.atNew(i);
            if (allocation != null) {
                MethodReference stub = bridge(Kind.INITIALIZE, allocation.getDeclaringClass(), Collections.emptyList());
                code.replaceInstruction(at, invoke(stub));
                continue;
            }
            Opcode opcode = op.getOpcode();
            Reference ref = op instanceof ReferenceInstruction ? ((ReferenceInstruction) op).getReference() : null;
            boolean parent = opcode == Opcode.INVOKE_SUPER || opcode == Opcode.INVOKE_SUPER_RANGE;
            Kind kind;
            Object target;
            boolean needsAccess = false;
            if (ref instanceof MethodReference || ref instanceof FieldReference) {
                if (opcode.name.startsWith("invoke-polymorphic")) throw new UnsupportedOperationException(opcode.name);
                Member member = parent ? parentMethod((MethodReference) ref) : resolve(ref);
                if (member instanceof Constructor<?>) {
                    int dest = plan.destination(i);
                    if (dest >= 0) {
                        construct(at, op, (Constructor<?>) member, dest);
                        added++;
                    }
                    continue;
                }
                String owner = ref instanceof MethodReference ? ((MethodReference) ref).getDefiningClass()
                        : ((FieldReference) ref).getDefiningClass();
                needsAccess = parent || !Modifier.isPublic(member.getModifiers())
                        || !accessible(member.getDeclaringClass()) || !accessible(type(owner));
                target = member;
                if (member instanceof Method) {
                    kind = Kind.CALL;
                    Method method = (Method) member;
                    needsAccess |= hiddenParameter(method.getParameterTypes()) || !accessible(method.getReturnType());
                } else {
                    kind = opcode.name.contains("get") ? Kind.READ : Kind.WRITE;
                    needsAccess |= !accessible(((Field) member).getType());
                }
            } else if (ref instanceof StringReference) {
                kind = Kind.STRING;
                target = ((StringReference) ref).getString();
            } else if (opcode == Opcode.RETURN || opcode == Opcode.RETURN_WIDE || opcode == Opcode.RETURN_OBJECT) {
                kind = Kind.RETURN;
                target = null;
            } else {
                if (ref instanceof TypeReference) {
                    String desc = ((TypeReference) ref).getType();
                    if (!accessible(type(desc))) throw new UnsupportedOperationException("Nonpublic type " + desc);
                } else if (ref != null) throw new UnsupportedOperationException(opcode.name);
                continue;
            }

            List<Entry> hooks = new ArrayList<>();
            for (int n = 0; n < entries.size(); n++) {
                Entry e = entries.get(n);
                if (kind != e.kind || !java.util.Objects.equals(target, e.member)) continue;
                int count = matched[n]++;
                if (e.occurrence == -1 || e.occurrence == count) hooks.add(e);
            }
            if (hooks.isEmpty() && !needsAccess) continue;
            if (kind == Kind.WRITE && Modifier.isFinal(((Field) target).getModifiers())) {
                throw new UnsupportedOperationException("Final field write");
            }
            Kind operation = parent ? Kind.SUPER : kind;
            MethodReference stub = bridge(operation, target, hooks);
            replace(at, op, operation, target, stub);
            if (kind == Kind.READ) added++;
            if (kind == Kind.STRING || kind == Kind.RETURN) added += 2;
        }
        for (int n = 0; n < entries.size(); ++n) {
            if (matched[n] <= Math.max(0, entries.get(n).occurrence)) {
                throw new IllegalArgumentException("No matching " + entries.get(n).kind + " instruction in " + source.getName());
            }
        }
    }

    PartialBody compile(File cache) throws Exception {
        rewrite();
        boolean isStatic = Modifier.isStatic(source.getModifiers());
        List<Class<?>> signature = new ArrayList<>();
        if (!isStatic) signature.add(source.getDeclaringClass());
        Collections.addAll(signature, source.getParameterTypes());
        List<ImmutableMethodParameter> params = new ArrayList<>();
        for (Class<?> cls : signature) {
            params.add(new ImmutableMethodParameter(TypeId.get(cls).getName(), null, null));
        }
        ImmutableMethod method = new ImmutableMethod(descriptor, "body", params,
                TypeId.get(exposedType(source.getReturnType())).getName(), Modifier.PUBLIC | Modifier.STATIC, null, null, code);
        ImmutableClassDef body = new ImmutableClassDef(descriptor, Modifier.PUBLIC | Modifier.FINAL,
                "Ljava/lang/Object;", null, null, null, null, Collections.singleton(method));
        Opcodes opcodes = Opcodes.forApi(Math.min(30, Build.VERSION.SDK_INT));
        DexPool pool = new DexPool(opcodes);
        pool.internClass(body);
        DexBackedDexFile bridges = new DexBackedDexFile(opcodes, emitter.bytes());
        for (org.jf.dexlib2.iface.ClassDef cls : bridges.getClasses()) pool.internClass(cls);
        MemoryDataStore output = new MemoryDataStore();
        pool.writeTo(output);
        byte[] bytes = output.getData();
        ClassLoader child = Build.VERSION.SDK_INT >= 26 ? Api26.load(bytes, loader) : legacy(bytes, loader, cache);
        Method run = child.loadClass(name).getDeclaredMethod("body", signature.toArray(new Class<?>[0]));
        return new PartialBody(run, isStatic, sites);
    }

    private static class Api26 {
        static ClassLoader load(byte[] bytes, ClassLoader loader) {
            return new dalvik.system.InMemoryDexClassLoader(ByteBuffer.wrap(bytes), loader);
        }
    }

    private static ClassLoader legacy(byte[] bytes, ClassLoader loader, File cache) throws Exception {
        File dex = File.createTempFile("partial", ".dex", cache);
        try {
            try (FileOutputStream stream = new FileOutputStream(dex)) {
                if (!dex.setReadOnly()) throw new java.io.IOException("Could not protect partial method");
                stream.write(bytes);
            }
            return new dalvik.system.DexClassLoader(dex.getPath(), cache.getPath(), null, loader);
        } finally {
            if (!dex.delete()) dex.deleteOnExit();
        }
    }
}
