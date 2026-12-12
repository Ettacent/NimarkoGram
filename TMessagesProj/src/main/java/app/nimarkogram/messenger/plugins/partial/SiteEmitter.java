/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import com.android.dx.Code;
import com.android.dx.DexMaker;
import com.android.dx.Local;
import com.android.dx.TypeId;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;

@SuppressWarnings({"unchecked", "rawtypes"})
final class SiteEmitter {
    private final String descriptor;
    private final TypeId owner;
    private final DexMaker maker = new DexMaker();

    SiteEmitter(String descriptor) {
        this.descriptor = descriptor;
        owner = TypeId.get(descriptor);
        maker.declare(owner, "PartialBridge.java", Modifier.PUBLIC | Modifier.FINAL, TypeId.OBJECT);
    }

    ImmutableMethodReference emit(int id, PartialBody.Site site) {
        int base = site.receiver ? 1 : 0;
        TypeId[] signature = new TypeId[base + site.params.length];
        if (site.receiver) signature[0] = TypeId.OBJECT;
        for (int i = 0; i < site.params.length; ++i) {
            signature[i + base] = site.params[i].isPrimitive() ? TypeId.get(site.params[i]) : TypeId.OBJECT;
        }
        String name = "at" + id;
        Class<?> exposed = BodyCompiler.exposedType(site.result);
        TypeId result = TypeId.get(exposed);
        Code code = maker.declare(owner.getMethod(result, name, signature), Modifier.PUBLIC | Modifier.STATIC);
        TypeId object = TypeId.OBJECT, array = TypeId.get(Object[].class);
        Local index = code.newLocal(TypeId.INT), args = code.newLocal(array);
        Local receiver = site.receiver ? code.getParameter(0, object) : code.newLocal(object);
        Local returned = code.newLocal(object);
        Local[] raw = new Local[site.params.length], values = new Local[site.params.length];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = code.getParameter(i + base, signature[i + base]);
            values[i] = site.params[i].isPrimitive()
                    ? code.newLocal(TypeId.get(PartialBody.box(site.params[i]))) : raw[i];
        }
        Local cast = null, unboxed = null;
        if (site.result != void.class) {
            cast = code.newLocal(TypeId.get(PartialBody.box(exposed)));
            if (site.result.isPrimitive()) unboxed = code.newLocal(result);
        }
        if (!site.receiver) code.loadConstant(receiver, null);
        if (raw.length == 0) code.loadConstant(args, null);
        else {
            code.loadConstant(index, raw.length);
            code.newArray(args, index);
        }
        for (int i = 0; i < raw.length; ++i) {
            if (values[i] != raw[i]) {
                TypeId wrapper = values[i].getType();
                code.invokeStatic(wrapper.getMethod(wrapper, "valueOf", signature[i + base]), values[i], raw[i]);
            }
            code.loadConstant(index, i);
            code.aput(args, index, values[i]);
        }
        code.loadConstant(index, id);
        code.invokeStatic(TypeId.get(PartialBody.class).getMethod(object, "dispatch", TypeId.INT, object, array),
                returned, index, receiver, args);
        if (site.result == void.class) {
            code.returnVoid();
        } else {
            code.cast(cast, returned);
            if (unboxed == null) code.returnValue(cast);
            else {
                code.invokeVirtual(cast.getType().getMethod(result, site.result.getName() + "Value"), unboxed, cast);
                code.returnValue(unboxed);
            }
        }
        List<String> types = new ArrayList<>();
        for (TypeId type : signature) types.add(type.getName());
        return new ImmutableMethodReference(descriptor, name, types, result.getName());
    }

    byte[] bytes() {
        return maker.generate();
    }
}
