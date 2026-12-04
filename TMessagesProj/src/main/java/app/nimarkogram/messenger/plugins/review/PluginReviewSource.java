/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.review;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class PluginReviewSource {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(
            0, 1, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
                Thread thread = new Thread(task, "PluginUpdateReview");
                thread.setDaemon(true);
                return thread;
            });

    private final File stage;
    private final String authorizedDigest;
    private final String id;
    private final File installed;
    private final File[] markers;
    private final BooleanSupplier current;
    private StructStat stageStamp;
    private StructStat installedStamp;
    private byte[] installedDigest;

    private PluginReviewSource(File stage, String authorizedDigest, File directory, String id,
            BooleanSupplier current) {
        this.stage = stage;
        this.authorizedDigest = authorizedDigest;
        this.id = id;
        this.current = current;
        installed = new File(directory, id + ".py");
        markers = new File[] {
                new File(directory, "." + id + ".py.update"),
                new File(directory, "." + id + ".py.update.deps"),
                new File(directory, "." + id + ".py.delete"),
                new File(directory.getParentFile(), "pip-libs/.plugin-update-" + id + ".artifacts.json")
        };
    }

    public static PluginReviewSource capture(File stage, String authorizedDigest, File directory,
            String id, boolean installedEntry, BooleanSupplier current) {
        if (directory == null || stage == null || authorizedDigest == null || id == null
                || !directory.equals(stage.getParentFile()) || !id.matches("[A-Za-z][A-Za-z0-9_-]{1,31}")
                || !stage.getName().matches("\\.plugin-install-[0-9a-f]{32}\\.stage")) {
            return null;
        }
        PluginReviewSource source = new PluginReviewSource(stage, authorizedDigest, directory, id, current);
        try {
            if (!source.ready(() -> true)) return null;
            source.stageStamp = stat(stage);
            source.installedStamp = stat(source.installed);
            if (installedEntry != (source.installedStamp != null) || !isRegular(source.stageStamp)) return null;
            if (source.stageStamp.st_size < 1 || source.stageStamp.st_size > PluginUpdateReview.MAX_BYTES) return null;
            if (installedEntry) {
                source.installedDigest = digest(read(source.installed, source.installedStamp, current));
            }
            return source.ready(() -> true) && source.pathsMatch() ? source : null;
        } catch (IOException | ErrnoException | RuntimeException ignored) {
            return null;
        }
    }

    public static boolean execute(Runnable task) {
        try {
            WORKER.execute(task);
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    public boolean isCurrent() {
        return current.getAsBoolean();
    }

    public PluginUpdateReview.Report compare(BooleanSupplier active) {
        BooleanSupplier canRead = () -> active.getAsBoolean() && isCurrent();
        try {
            if (!ready(active) || !pathsMatch()) return PluginUpdateReview.unavailable();
            byte[] oldSource = null;
            if (installedStamp != null) {
                oldSource = read(installed, installedStamp, canRead);
                if (!Arrays.equals(installedDigest, digest(oldSource)) || !ready(active)) {
                    return PluginUpdateReview.unavailable();
                }
            }
            byte[] newSource = read(stage, stageStamp, canRead);
            if (!authorizedDigest.equals(hex(digest(newSource))) || !ready(active)) {
                return PluginUpdateReview.unavailable();
            }

            PluginUpdateReview.Report report = oldSource == null ? PluginUpdateReview.inspect(newSource, id)
                    : PluginUpdateReview.compare(oldSource, newSource, id);
            return pathsMatch() && ready(active) ? report : PluginUpdateReview.unavailable();
        } catch (IOException | ErrnoException | RuntimeException ignored) {
            return PluginUpdateReview.unavailable();
        }
    }

    private boolean ready(BooleanSupplier active) throws ErrnoException {
        if (!active.getAsBoolean() || !isCurrent()) return false;
        for (File marker : markers) {
            if (stat(marker) != null) return false;
        }
        return true;
    }

    private boolean pathsMatch() throws ErrnoException {
        return same(stageStamp, stat(stage)) && same(installedStamp, stat(installed));
    }

    private static StructStat stat(File file) throws ErrnoException {
        try {
            return Os.lstat(file.getPath());
        } catch (ErrnoException error) {
            if (error.errno == OsConstants.ENOENT) return null;
            throw error;
        }
    }

    private static boolean same(StructStat expected, StructStat actual) {
        if (expected == null || actual == null) return expected == actual;
        return expected.st_dev == actual.st_dev && expected.st_ino == actual.st_ino
                && expected.st_mode == actual.st_mode && expected.st_size == actual.st_size
                && expected.st_ctime == actual.st_ctime && expected.st_mtime == actual.st_mtime
                && (android.os.Build.VERSION.SDK_INT < 27
                        || expected.st_ctim.equals(actual.st_ctim) && expected.st_mtim.equals(actual.st_mtim));
    }

    private static byte[] read(File file, StructStat expected, BooleanSupplier active)
            throws IOException, ErrnoException {
        if (!isRegular(expected)
                || expected.st_size < 1 || expected.st_size > PluginUpdateReview.MAX_BYTES
                || !active.getAsBoolean()) throw new IOException();
        FileDescriptor descriptor = Os.open(file.getPath(), OsConstants.O_RDONLY | OsConstants.O_NOFOLLOW
                | OsConstants.O_NONBLOCK | OsConstants.O_CLOEXEC, 0);
        try {
            if (!same(expected, Os.fstat(descriptor))) throw new IOException();
            byte[] bytes = new byte[(int) expected.st_size];
            for (int offset = 0; offset < bytes.length;) {
                if (!active.getAsBoolean()) throw new IOException();
                int count = Os.read(descriptor, bytes, offset, Math.min(16 * 1024, bytes.length - offset));
                if (count <= 0) throw new IOException();
                offset += count;
            }
            if (!same(expected, Os.fstat(descriptor)) || !same(expected, stat(file))) throw new IOException();
            return bytes;
        } finally {
            Os.close(descriptor);
        }
    }

    private static boolean isRegular(StructStat stat) {
        return stat != null && (stat.st_mode & OsConstants.S_IFMT) == OsConstants.S_IFREG;
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String hex(byte[] digest) {
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte value : digest) {
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
            hex.append(Character.forDigit(value & 0xf, 16));
        }
        return hex.toString();
    }
}
