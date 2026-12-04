/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import android.os.Handler;
import android.os.Looper;
import app.nimarkogram.messenger.infocards.InfoCardsConfig;

public final class UserCardActions {
    private UserCardActions() {}

    private static final class Writes {
        static final Handler MAIN = new Handler(Looper.getMainLooper());
        static final ThreadPoolExecutor IO = new ThreadPoolExecutor(0, 1, 20, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(24), work -> {
                    Thread writer = new Thread(work, "nm-card-settings");
                    writer.setDaemon(true);
                    return writer;
                });
    }

    public static UserCard save(UserCard draft) {
        UserCard saved = UserCards.save(draft);
        applyLayout(draft.id == 0 ? saved.id : 0);
        return saved;
    }

    public static void delete(int id) {
        UserCards.delete(id);
        applyLayout(0);
    }

    private static void applyLayout(int created) {
        InfoCardsConfig.onUserCardDefinitionsChanged(created);
    }

    static void writeAsync(UserCard expected, boolean delete, BiConsumer<Integer, RuntimeException> done) {
        try {
            Writes.IO.execute(() -> {
                final int created;
                try {
                    if (delete) {
                        synchronized (UserCards.class) {
                            if (expected.id == 0 || UserCards.get(expected.id) != expected) {
                                throw UserCards.invalid(UserCards.Problem.STALE);
                            }
                            UserCards.delete(expected.id);
                        }
                        created = 0;
                    } else {
                        UserCard saved = UserCards.save(expected);
                        created = expected.id == 0 ? saved.id : 0;
                    }
                } catch (IllegalArgumentException | IllegalStateException problem) {
                    Writes.MAIN.post(() -> done.accept(0, problem));
                    return;
                }
                Writes.MAIN.post(() -> {
                    applyLayout(created);
                    done.accept(created, null);
                });
            });
        } catch (RejectedExecutionException busy) {
            done.accept(0, busy);
        }
    }
}
