import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class LocalTimerStand {
    public static void main(String[] args) throws Exception {
        var primary = new ScheduledThreadPoolExecutor(1);
        var backup = new ScheduledThreadPoolExecutor(1);
        var caller = new ScheduledThreadPoolExecutor(1);
        var first = new AtomicLong(-1);
        var second = new AtomicLong(-1);
        var published = new AtomicLong(-1);
        var received = new AtomicLong(-1);
        primary.prestartAllCoreThreads();
        backup.prestartAllCoreThreads();
        caller.prestartAllCoreThreads();
        long start = System.nanoTime();
        primary.schedule(() -> {
            first.set(System.nanoTime() - start);
            published.set(System.nanoTime() - start);
            caller.schedule(() -> received.set(System.nanoTime() - start),
                    args[0].equals("caller") ? 800 : 0, TimeUnit.MILLISECONDS);
        }, 400, TimeUnit.MILLISECONDS);
        backup.schedule(() -> second.set(System.nanoTime() - start), 500, TimeUnit.MILLISECONDS);
        System.out.println("ready");
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while ((second.get() < 0 || received.get() < 0) && System.nanoTime() < timeout) {
            Thread.sleep(5);
        }
        try {
            if (first.get() < 0 || second.get() < 0 || received.get() < 0)
                throw new IllegalStateException("markers not observed");
            System.out.printf("%d %d %d%n", first.get()/1_000_000L - 400L,
                    second.get()/1_000_000L - 500L,
                    (received.get() - published.get())/1_000_000L);
        } finally {
            primary.shutdownNow();
            backup.shutdownNow();
            caller.shutdownNow();
        }
    }
}
