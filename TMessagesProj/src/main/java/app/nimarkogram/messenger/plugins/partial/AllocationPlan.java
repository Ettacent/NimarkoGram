/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import com.android.dx.TypeId;
import java.lang.reflect.Constructor;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.builder.BuilderInstruction;
import org.jf.dexlib2.builder.BuilderOffsetInstruction;
import org.jf.dexlib2.builder.BuilderSwitchPayload;
import org.jf.dexlib2.builder.BuilderTryBlock;
import org.jf.dexlib2.builder.instruction.BuilderSwitchElement;
import org.jf.dexlib2.iface.instruction.*;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.iface.reference.TypeReference;
import org.jf.dexlib2.util.MethodUtil;

final class AllocationPlan {
    private final Map<Integer, Constructor<?>> allocations = new HashMap<>();
    private final Map<Integer, Integer> destinations = new HashMap<>();

    Constructor<?> atNew(int index) {
        return allocations.get(index);
    }

    int destination(int initIndex) {
        Integer register = destinations.get(initIndex);
        return register == null ? -1 : register;
    }

    static AllocationPlan analyze(List<BuilderInstruction> original, Map<Integer, Constructor<?>> constructors) {
        return analyze(original, constructors, null);
    }

    static AllocationPlan analyze(List<BuilderInstruction> original, Map<Integer, Constructor<?>> constructors,
                                  List<BuilderTryBlock> tryBlocks) {
        AllocationPlan plan = new AllocationPlan();
        if (constructors.isEmpty()) return plan;
        BitSet entries = new BitSet(original.size());
        for (int i = 0; i < original.size(); i++) {
            BuilderInstruction op = original.get(i);
            if (tryBlocks == null && !op.getLocation().getLabels().isEmpty()) entries.set(i);
            if (op instanceof BuilderOffsetInstruction) {
                entries.set(((BuilderOffsetInstruction) op).getTarget().getLocation().getIndex());
            } else if (op instanceof BuilderSwitchPayload) {
                for (BuilderSwitchElement element : ((BuilderSwitchPayload) op).getSwitchElements()) {
                    entries.set(element.getTarget().getLocation().getIndex());
                }
            }
        }
        if (tryBlocks != null) {
            for (BuilderTryBlock block : tryBlocks) {
                entries.set(block.exceptionHandler.getHandler().getLocation().getIndex());
            }
        }
        for (Map.Entry<Integer, Constructor<?>> entry : constructors.entrySet()) {
            int init = entry.getKey();
            Constructor<?> constructor = entry.getValue();
            if (init <= 0 || init >= original.size()) throw unsupported(init);
            int receiver = receiver(original.get(init), constructor, init);
            for (int start = init - 1; start >= 0 && !entries.get(start + 1); start--) {
                BuilderInstruction op = original.get(start);
                if (op.getOpcode() == Opcode.NEW_INSTANCE && ((OneRegisterInstruction) op).getRegisterA() == receiver) {
                    TypeReference type = (TypeReference) ((ReferenceInstruction) op).getReference();
                    if (!type.getType().equals(TypeId.get(constructor.getDeclaringClass()).getName())
                            || plan.allocations.put(start, constructor) != null) throw unsupported(init);
                    plan.destinations.put(init, receiver);
                    break;
                }
                if (!op.getOpcode().canContinue() || op.getOpcode().odexOnly() || op instanceof BuilderOffsetInstruction
                        || op instanceof PayloadInstruction || op.getOpcode() == Opcode.MOVE_EXCEPTION
                        || touches(op, receiver)) break;
            }
            if (!plan.destinations.containsKey(init)) throw unsupported(init);
        }
        return plan;
    }

    private static int receiver(BuilderInstruction op, Constructor<?> constructor, int index) {
        if (op.getOpcode() != Opcode.INVOKE_DIRECT && op.getOpcode() != Opcode.INVOKE_DIRECT_RANGE) {
            throw unsupported(index);
        }
        MethodReference ref = (MethodReference) ((ReferenceInstruction) op).getReference();
        Class<?>[] params = constructor.getParameterTypes();
        VariableRegisterInstruction registers = (VariableRegisterInstruction) op;
        if (!"<init>".equals(ref.getName()) || !"V".equals(ref.getReturnType())
                || !TypeId.get(constructor.getDeclaringClass()).getName().equals(ref.getDefiningClass())
                || params.length != ref.getParameterTypes().size()
                || registers.getRegisterCount() != MethodUtil.getParameterRegisterCount(ref, false)) {
            throw unsupported(index);
        }
        int receiver = word(registers, 0);
        if (receiver > 255) throw unsupported(index);
        int next = 1;
        for (int i = 0; i < params.length; i++) {
            if (!TypeId.get(params[i]).getName().contentEquals(ref.getParameterTypes().get(i))) throw unsupported(index);
            int low = word(registers, next++);
            if (low == receiver) throw unsupported(index);
            if (params[i] == long.class || params[i] == double.class) {
                int high = word(registers, next++);
                if (high == receiver || high != low + 1) throw unsupported(index);
            }
        }
        return receiver;
    }

    private static int word(VariableRegisterInstruction op, int index) {
        if (op instanceof RegisterRangeInstruction) return ((RegisterRangeInstruction) op).getStartRegister() + index;
        FiveRegisterInstruction r = (FiveRegisterInstruction) op;
        switch (index) {
            case 0: return r.getRegisterC();
            case 1: return r.getRegisterD();
            case 2: return r.getRegisterE();
            case 3: return r.getRegisterF();
            case 4: return r.getRegisterG();
            default: throw new IllegalArgumentException("Invalid register index");
        }
    }

    private static boolean touches(BuilderInstruction op, int register) {
        if (op instanceof VariableRegisterInstruction) {
            VariableRegisterInstruction r = (VariableRegisterInstruction) op;
            for (int i = 0; i < r.getRegisterCount(); i++) {
                if (word(r, i) == register) return true;
            }
            return false;
        }
        if (!(op instanceof OneRegisterInstruction)) return op.getOpcode() != Opcode.NOP;
        Opcode opcode = op.getOpcode();
        int a = ((OneRegisterInstruction) op).getRegisterA();
        if (a == register || (a + 1 == register && (opcode.setsWideRegister()
                || opcode == Opcode.APUT_WIDE || opcode == Opcode.IPUT_WIDE || opcode == Opcode.SPUT_WIDE))) return true;
        if (!(op instanceof TwoRegisterInstruction)) return false;
        int b = ((TwoRegisterInstruction) op).getRegisterB();
        if (b == register || (b + 1 == register && wideSource(opcode))) return true;
        if (!(op instanceof ThreeRegisterInstruction)) return false;
        int c = ((ThreeRegisterInstruction) op).getRegisterC();
        return c == register || (c + 1 == register && wideSource(opcode)
                && opcode != Opcode.SHL_LONG && opcode != Opcode.SHR_LONG && opcode != Opcode.USHR_LONG);
    }

    private static boolean wideSource(Opcode opcode) {
        switch (opcode) {
            case AGET_WIDE: case IGET_WIDE:
            case INT_TO_LONG: case INT_TO_DOUBLE: case FLOAT_TO_LONG: case FLOAT_TO_DOUBLE:
            case SHL_LONG_2ADDR: case SHR_LONG_2ADDR: case USHR_LONG_2ADDR:
                return false;
            case CMP_LONG: case CMPL_DOUBLE: case CMPG_DOUBLE:
            case LONG_TO_INT: case LONG_TO_FLOAT: case DOUBLE_TO_INT: case DOUBLE_TO_FLOAT:
                return true;
            default:
                return opcode.setsWideRegister();
        }
    }

    private static UnsupportedOperationException unsupported(int index) {
        return new UnsupportedOperationException("Unsupported constructor allocation at instruction " + index);
    }
}
