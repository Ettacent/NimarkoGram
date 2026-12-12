/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import com.android.dx.TypeId;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.MethodImplementation;

final class AppMethods {
    private static final ConcurrentHashMap<String, String> locations = new ConcurrentHashMap<>();
    private static WeakReference<DexBackedDexFile> last = new WeakReference<>(null);
    private static String lastFile;

    private static synchronized DexBackedDexFile load(ZipFile apk, ZipEntry entry) throws IOException {
        String key = apk.getName() + "!" + entry.getName();
        DexBackedDexFile cached = last.get();
        if (cached != null && key.equals(lastFile)) return cached;
        if (entry.getSize() < 112 || entry.getSize() > 96 * 1024 * 1024) throw new IOException("Unexpected DEX size");
        byte[] bytes = new byte[(int) entry.getSize()];
        try (DataInputStream stream = new DataInputStream(apk.getInputStream(entry))) {
            stream.readFully(bytes);
        }
        DexBackedDexFile dex = new DexBackedDexFile(null, bytes);
        lastFile = key;
        last = new WeakReference<>(dex);
        return dex;
    }

    static MethodImplementation read(String path, Method method) throws IOException {
        String owner = TypeId.get(method.getDeclaringClass()).getName();
        String result = TypeId.get(method.getReturnType()).getName();
        List<String> params = new ArrayList<>();
        for (Class<?> type : method.getParameterTypes()) params.add(TypeId.get(type).getName());
        String key = path + "!" + owner;
        try (ZipFile apk = new ZipFile(path)) {
            String hint = locations.get(key);
            List<ZipEntry> files = new ArrayList<>();
            if (hint != null) {
                ZipEntry entry = apk.getEntry(hint);
                if (entry != null) files.add(entry);
            }
            if (files.isEmpty()) {
                for (int i = 1; ; i++) {
                    ZipEntry entry = apk.getEntry(i == 1 ? "classes.dex" : "classes" + i + ".dex");
                    if (entry == null) break;
                    files.add(entry);
                }
            }
            for (ZipEntry file : files) {
                DexBackedDexFile dex = load(apk, file);
                for (ClassDef def : dex.getClasses()) {
                    if (!owner.equals(def.getType())) continue;
                    locations.put(key, file.getName());
                    for (org.jf.dexlib2.iface.Method candidate : def.getMethods()) {
                        if (candidate.getName().equals(method.getName()) && result.equals(candidate.getReturnType())
                                && params.equals(candidate.getParameterTypes()) && candidate.getImplementation() != null) {
                            return candidate.getImplementation();
                        }
                    }
                    throw new IllegalArgumentException("No method body for " + method);
                }
            }
        }
        throw new IllegalArgumentException("Target class is outside this app");
    }
}
