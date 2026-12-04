/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class CardSource {
    public interface Callback {
        void onResult(String value, boolean failed);
    }

    public interface Handle {
        void cancel();
    }

    static final long TIMEOUT_MS = 10_000;
    private static final int MAX_WORK = 12;
    private static final int MAX_WAITERS = 64;
    private static final int MAX_CACHE = 32;
    private static final long SUCCESS_TTL_MS = 60_000;
    private static final long FAILURE_TTL_MS = 10_000;
    private static final long FORCE_COOLDOWN_MS = 2_000;

    private static final class Instance {
        static final Handler MAIN = new Handler(Looper.getMainLooper());
        static final Owner OWNER = new Owner(CardHttp::fetch, MAIN::post,
                CardNetworkPolicy::allowed, () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()), TIMEOUT_MS);
    }

    public static Handle load(UserCard card, boolean force, Callback callback) {
        return Instance.OWNER.load(card, force, callback);
    }

    static Handle test(UserCard card, Callback callback) {
        return Instance.OWNER.load(card, LoadMode.TEST, callback);
    }

    private enum LoadMode { CACHED, FORCE, TEST }

    interface Fetcher {
        String fetch(String url, String path, Cancellation cancellation) throws IOException;
    }

    static final class Cancellation {
        private Runnable abort;
        private boolean canceled;

        synchronized void attach(Runnable abort) {
            if (canceled) abort.run();
            else this.abort = abort;
        }

        synchronized boolean isCanceled() {
            return canceled;
        }

        synchronized void cancel() {
            canceled = true;
            if (abort != null) {
                abort.run();
                abort = null;
            }
        }
    }

    static final class Owner {
        private final Fetcher fetcher;
        private final Consumer<Runnable> main;
        private final BooleanSupplier allowed;
        private final LongSupplier elapsed;
        private final long timeoutMs;
        final ThreadPoolExecutor workers = new ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(MAX_WORK), task -> thread(task, "nm-card-source"));
        final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(1,
                task -> thread(task, "nm-card-deadline"));

        private final Map<Key, Work> active = new HashMap<>();
        private final LinkedHashMap<Key, Result> cache = new LinkedHashMap<>(MAX_CACHE, 0.75f, true);

        Owner(Fetcher fetcher, Consumer<Runnable> main, BooleanSupplier allowed, LongSupplier elapsed, long timeoutMs) {
            this.fetcher = fetcher;
            this.main = main;
            this.allowed = allowed;
            this.elapsed = elapsed;
            this.timeoutMs = timeoutMs;
            workers.allowCoreThreadTimeOut(true);
            deadlines.setRemoveOnCancelPolicy(true);
        }

        private static Thread thread(Runnable task, String name) {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        }

        Handle load(UserCard card, boolean force, Callback callback) {
            return load(card, force ? LoadMode.FORCE : LoadMode.CACHED, callback);
        }

        private Handle load(UserCard card, LoadMode mode, Callback callback) {
            Ticket ticket = new Ticket(Objects.requireNonNull(callback));
            if (card == null || !allowed.getAsBoolean()) return deliver(ticket, null);

            Key key;
            try {
                key = new Key(CardEndpoint.normalize(card.url), CardData.path(card.path));
            } catch (UserCards.ValidationException e) {
                return deliver(ticket, null);
            }
            synchronized (this) {
                Work work = active.get(key);
                Result hit = cache.get(key);
                long now = elapsed.getAsLong();
                if ((work == null || work.pendingStart != null) && mode != LoadMode.TEST
                        && hit != null && hit.fresh(mode == LoadMode.FORCE, now)) {
                    return deliver(ticket, hit.value);
                }
                if (work != null) {
                    if (work.waiters.size() < MAX_WAITERS) return work.add(ticket);
                    return deliver(ticket, null);
                }
                if (active.size() >= MAX_WORK) return deliver(ticket, null);

                work = new Work(key);
                work.add(ticket);
                active.put(key, work);
                Work started = work;
                long delay = mode == LoadMode.TEST && hit != null && hit.fresh(true, now)
                        ? FORCE_COOLDOWN_MS - (now - hit.fetchedAt) : 0;
                try {
                    work.deadline = deadlines.schedule(() -> finish(started, null, true),
                            delay + timeoutMs, TimeUnit.MILLISECONDS);
                    if (delay > 0) {
                        work.pendingStart = deadlines.schedule(() -> startAfterCooldown(started),
                                delay, TimeUnit.MILLISECONDS);
                    } else {
                        workers.execute(work);
                    }
                } catch (RejectedExecutionException e) {
                    retire(work);
                    ticket.work = null;
                    return deliver(ticket, null);
                }
            }
            return ticket;
        }

        private synchronized void startAfterCooldown(Work work) {
            if (active.get(work.key) != work) return;
            work.pendingStart = null;
            try {
                workers.execute(work);
            } catch (RejectedExecutionException e) {
                finish(work, null, false);
            }
        }

        private Handle deliver(Ticket ticket, String value) {
            main.accept(() -> ticket.dispatch(value));
            return ticket;
        }

        private void finish(Work work, String value, boolean timedOut) {
            ArrayList<Ticket> waiters;
            synchronized (this) {
                if (active.get(work.key) != work) return;
                retire(work);
                if (timedOut) abort(work);
                cache.put(work.key, new Result(value, elapsed.getAsLong()));
                if (cache.size() > MAX_CACHE) cache.remove(cache.keySet().iterator().next());
                waiters = work.waiters;
                for (Ticket waiter : waiters) waiter.work = null;
            }
            for (Ticket waiter : waiters) deliver(waiter, value);
        }

        private void retire(Work work) {
            active.remove(work.key);
            if (work.pendingStart != null) work.pendingStart.cancel(false);
            if (work.deadline != null) work.deadline.cancel(false);
        }

        private void abort(Work work) {
            work.cancellation.cancel();
            workers.remove(work);
        }

        private final class Work implements Runnable {
            final Key key;
            final Cancellation cancellation = new Cancellation();
            final ArrayList<Ticket> waiters = new ArrayList<>();
            ScheduledFuture<?> pendingStart;
            ScheduledFuture<?> deadline;

            Work(Key key) {
                this.key = key;
            }

            Ticket add(Ticket ticket) {
                ticket.work = this;
                waiters.add(ticket);
                return ticket;
            }

            @Override
            public void run() {
                String value = null;
                try {
                    if (!cancellation.isCanceled() && allowed.getAsBoolean()) {
                        value = fetcher.fetch(key.url, key.path, cancellation);
                    }
                } catch (IOException | RuntimeException ignored) {
                } finally {
                    finish(this, value, false);
                }
            }
        }

        private final class Ticket implements Handle {
            private Callback callback;
            private Work work;

            Ticket(Callback callback) {
                this.callback = callback;
            }

            @Override
            public void cancel() {
                synchronized (Owner.this) {
                    callback = null;
                    if (work == null) return;
                    Work current = work;
                    work = null;
                    current.waiters.remove(this);
                    if (current.waiters.isEmpty()) {
                        retire(current);
                        abort(current);
                    }
                }
            }

            void dispatch(String value) {
                Callback target;
                synchronized (Owner.this) {
                    target = callback;
                    callback = null;
                }
                if (target != null) {
                    String result = allowed.getAsBoolean() ? value : null;
                    target.onResult(result, result == null);
                }
            }
        }
    }

    private static final class Key {
        final String url, path;

        Key(String url, String path) {
            this.url = url;
            this.path = path;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key key = (Key) other;
            return url.equals(key.url) && path.equals(key.path);
        }

        @Override
        public int hashCode() {
            return 31 * url.hashCode() + path.hashCode();
        }
    }

    private static final class Result {
        final String value;
        final long fetchedAt;

        Result(String value, long fetchedAt) {
            this.value = value;
            this.fetchedAt = fetchedAt;
        }

        boolean fresh(boolean force, long now) {
            long ttl = force ? FORCE_COOLDOWN_MS : value == null ? FAILURE_TTL_MS : SUCCESS_TTL_MS;
            long age = now - fetchedAt;
            return age >= 0 && age < ttl;
        }
    }

    private CardSource() {}
}
