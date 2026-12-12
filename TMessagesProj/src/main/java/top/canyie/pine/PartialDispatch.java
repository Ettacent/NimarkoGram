/* Modifications Copyright (C) 2026 Ettacent */
package top.canyie.pine;

import android.util.Log;
import app.nimarkogram.messenger.plugins.partial.PartialBody;
import top.canyie.pine.callback.MethodHook;

public final class PartialDispatch {
    private PartialDispatch() {}

    public static Object invoke(Pine.HookRecord record, Object receiver, Object[] args, PartialBody body) throws Throwable {
        if (body == null || PineConfig.disableHooks) return Pine.handleCall(record, receiver, args);
        MethodHook[] callbacks = record.getCallbacks();
        Pine.CallFrame frame = new Pine.CallFrame(record, receiver, args);
        int count = 0;
        while (count < callbacks.length && !frame.returnEarly) {
            MethodHook hook = callbacks[count++];
            try {
                hook.beforeCall(frame);
            } catch (Throwable failure) {
                Log.e("NimarkoGram", "Before hook failed", failure);
                frame.resetResult();
            }
        }
        if (!frame.returnEarly) {
            try {
                frame.setResult(body.invoke(frame.thisObject, frame.args));
            } catch (Throwable failure) {
                frame.setThrowable(failure);
            }
        }
        while (count > 0) {
            Object value = frame.getResult();
            Throwable original = frame.getThrowable();
            try {
                callbacks[--count].afterCall(frame);
            } catch (Throwable failure) {
                if (original != null) frame.setThrowable(original);
                else frame.setResult(value);
                Log.e("NimarkoGram", "After hook failed", failure);
            }
        }
        return frame.getResultOrThrowable();
    }
}
