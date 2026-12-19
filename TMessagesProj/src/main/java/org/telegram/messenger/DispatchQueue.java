/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 7.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2020.
 */

package org.telegram.messenger;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;

import java.util.concurrent.atomic.AtomicInteger;
public class DispatchQueue extends Thread {

    private static final int THREAD_PRIORITY_DEFAULT = -1000;

    private volatile Handler handler = null;
    private final CountDownLatch syncLatch = new CountDownLatch(1);
    private volatile boolean recycleRequested;
    private long lastTaskTime;
    private static final AtomicInteger indexPointer = new AtomicInteger();
    public final int index = indexPointer.getAndIncrement();
    private int threadPriority = THREAD_PRIORITY_DEFAULT;

    private Runnable initialTask;
    private volatile boolean asynchronousStartup;
    private ArrayList<PendingTask> pendingTasks;

    private static final class PendingTask {
        final Runnable runnable;
        final long delay;

        PendingTask(Runnable runnable, long delay) {
            this.runnable = runnable;
            this.delay = delay;
        }
    }
    public DispatchQueue(final String threadName) {
        this(threadName, true);
    }

    public DispatchQueue(final String threadName, boolean start) {
        setName(threadName);
        if (start) {
            start();
        }
    }

    public DispatchQueue(final String threadName, boolean start, int priority) {
        this.threadPriority = priority;
        setName(threadName);
        if (start) {
            start();
        }
    }

    public synchronized void start(Runnable initialTask) {
        if (getState() != State.NEW) {
            throw new IllegalThreadStateException();
        }
        this.initialTask = initialTask;
        asynchronousStartup = true;
        if (initialTask != null) {
            lastTaskTime = SystemClock.elapsedRealtime();
        }
        super.start();
    }

    private Handler awaitHandler() {
        if (recycleRequested) return null;
        if (handler == null) {
            try {
                syncLatch.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return recycleRequested ? null : handler;
    }

    public void sendMessage(Message msg, int delay) {
        Handler target = awaitHandler();
        if (target == null || msg == null) return;
        try {
            target.sendMessageDelayed(msg, Math.max(0, delay));
        } catch (IllegalStateException alreadySent) {
            FileLog.e(alreadySent, false);
        }
    }

    public void cancelRunnable(Runnable runnable) {
        Handler target = awaitHandler();
        if (target != null) target.removeCallbacks(runnable);
    }

    public void cancelRunnables(Runnable[] runnables) {
        Handler target = awaitHandler();
        if (target == null || runnables == null) return;
        for (Runnable runnable : runnables) {
            target.removeCallbacks(runnable);
        }
    }

    public boolean postRunnable(Runnable runnable) {
        lastTaskTime = SystemClock.elapsedRealtime();
        return postRunnable(runnable, 0);
    }

    public boolean postToFrontRunnable(Runnable runnable) {
        Handler target = awaitHandler();
        return target != null && target.postAtFrontOfQueue(runnable);
    }

    public boolean postRunnable(Runnable runnable, long delay) {
        if (recycleRequested) return false;
        if (asynchronousStartup && handler == null && enqueueBeforeReady(runnable, delay)) return true;
        Handler target = awaitHandler();
        return target != null && target.postDelayed(runnable, Math.max(0L, delay));
    }

    private synchronized boolean enqueueBeforeReady(Runnable runnable, long delay) {
        if (recycleRequested || !asynchronousStartup || handler != null) {
            return false;
        }
        if (pendingTasks == null) {
            pendingTasks = new ArrayList<>();
        }
        pendingTasks.add(new PendingTask(runnable, delay));
        return true;
    }

    public void cleanupQueue() {
        Handler target = awaitHandler();
        if (target != null) target.removeCallbacksAndMessages(null);
    }

    public void handleMessage(Message inputMessage) {

    }

    public long getLastTaskTime() {
        return lastTaskTime;
    }

    public void recycle() {
        recycleRequested = true;
        syncLatch.countDown();
        Handler current = handler;
        if (current != null) current.getLooper().quit();
    }

    @Override
    public void run() {
        Looper.prepare();
        Handler preparedHandler = new Handler(Looper.myLooper(), msg -> {
            DispatchQueue.this.handleMessage(msg);
            return true;
        });
        synchronized (this) {
            if (initialTask != null) {
                preparedHandler.post(initialTask);
                initialTask = null;
            }
            if (pendingTasks != null) {
                for (PendingTask task : pendingTasks) {
                    if (task.delay <= 0) {
                        preparedHandler.post(task.runnable);
                    } else {
                        preparedHandler.postDelayed(task.runnable, task.delay);
                    }
                }
                pendingTasks = null;
            }
            handler = preparedHandler;
        }
        syncLatch.countDown();
        if (recycleRequested) preparedHandler.getLooper().quit();
        if (threadPriority != THREAD_PRIORITY_DEFAULT) {
            Process.setThreadPriority(threadPriority);
        }
        Looper.loop();
    }

    public boolean isReady() {
        return handler != null;
    }

    public Handler getHandler() {
        return handler;
    }
}
