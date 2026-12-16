package org.netevolve.localtimer;

import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Device-only fixture. Does not load the app or create network traffic. */
public class TimerProbe {
    private static final long PRIMARY_MS = 400;
    private static final long BACKUP_MS = 600;
    private static final long RELEASE_MS = 1300;
    private static final long CALLER_MS = 800;

    private static final class Mark {
        final long monotonic = System.nanoTime();
        final long elapsed = SystemClock.elapsedRealtimeNanos();
        final long threadCpu = Debug.threadCpuTimeNanos();
        final int tid = Process.myTid();

        void print(String mode, String role, long dueNano) {
            System.out.printf("MARK %s %s %d %d %d %d %d%n",
                mode, role, tid, monotonic, elapsed, threadCpu, dueNano);
        }
    }

    private static ScheduledThreadPoolExecutor timer(String name) {
        ScheduledThreadPoolExecutor exec = new ScheduledThreadPoolExecutor(1,
                r -> new Thread(r, name));
        exec.prestartCoreThread();
        return exec;
    }

    private static void run(String mode) throws InterruptedException {
        ScheduledThreadPoolExecutor primary = timer("NEDiagPrimary");
        ScheduledThreadPoolExecutor backup = timer("NEDiagBackup");
        ScheduledThreadPoolExecutor caller = timer("NEDiagCaller");
        CountDownLatch armed = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(3);
        AtomicReference<Mark> first = new AtomicReference<>();
        AtomicReference<Mark> second = new AtomicReference<>();
        AtomicReference<Mark> received = new AtomicReference<>();
        AtomicReference<Mark> published = new AtomicReference<>();
        try {
            if (mode.equals("queued")) {
                Runnable hold = () -> {
                    armed.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Gate was not released");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                };
                primary.execute(hold);
                backup.execute(hold);
                if (!armed.await(3, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timer gates were not reached");
                }
            }

            long start = System.nanoTime();
            long mainDue = start + TimeUnit.MILLISECONDS.toNanos(PRIMARY_MS);
            primary.schedule(() -> {
                first.set(new Mark());
                published.set(new Mark());
                caller.schedule(() -> {
                    received.set(new Mark());
                    done.countDown();
                }, mode.equals("caller") ? CALLER_MS : 0, TimeUnit.MILLISECONDS);
                done.countDown();
            }, PRIMARY_MS, TimeUnit.MILLISECONDS);
            long backupDue = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BACKUP_MS);
            backup.schedule(() -> {
                second.set(new Mark());
                done.countDown();
            }, BACKUP_MS, TimeUnit.MILLISECONDS);
            if (mode.equals("queued")) {
                long remaining = start + TimeUnit.MILLISECONDS.toNanos(RELEASE_MS) - System.nanoTime();
                if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining);
                release.countDown();
            }
            if (!done.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Not all marks were delivered");
            }
            first.get().print(mode, "primary", mainDue);
            second.get().print(mode, "backup", backupDue);
            published.get().print(mode, "published", first.get().monotonic);
            received.get().print(mode, "caller", published.get().monotonic);
        } finally {
            release.countDown();
            primary.shutdownNow();
            backup.shutdownNow();
            caller.shutdownNow();
        }
    }

    public static void main(String[] args) throws InterruptedException {
        Mark begin = new Mark();
        begin.print("run", "start", begin.monotonic);
        for (String mode : new String[] {"normal", "caller", "queued"}) run(mode);
        Mark end = new Mark();
        end.print("run", "end", end.monotonic);
        System.out.println("COMPLETE LOCAL_SYNTHETIC");
    }
}
