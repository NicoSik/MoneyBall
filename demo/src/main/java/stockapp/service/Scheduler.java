package stockapp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Background jobs.
 *
 * <p>One of them, the <b>holdings day</b>: once daily after the US close, it
 * syncs eToro and the linked banks when they are configured, then fetches the
 * closes and rates the holdings value history is missing. After the US close,
 * because that is when the last of the day's prices (US listings, eToro) are
 * final.
 *
 * <p>Every task body is wrapped in a catch-all. A scheduled task that throws is
 * silently cancelled for the rest of the process lifetime, which is a
 * particularly annoying failure mode to debug.
 */
public final class Scheduler implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(Scheduler.class);

    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");
    /** 20 minutes after the close, late enough for the closing print to settle. */
    private static final LocalTime END_OF_DAY_JOB = LocalTime.of(16, 20);

    private final ScheduledExecutorService executor;
    private final EtoroSyncService etoroSync;
    private final BankSyncService bankSync;
    private final HoldingsHistorySync historySync;

    public Scheduler(EtoroSyncService etoroSync, BankSyncService bankSync, HoldingsHistorySync historySync) {
        this.etoroSync = etoroSync;
        this.bankSync = bankSync;
        this.historySync = historySync;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "moneyball-scheduler");
            // Daemon: a background job must never keep the JVM alive on Ctrl-C.
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        scheduleDaily("holdings day", END_OF_DAY_JOB, this::holdingsDay);
        log.info("Holdings day runs daily at {} {}", END_OF_DAY_JOB, MARKET_ZONE.getId());
    }

    /**
     * Syncs eToro and the linked banks, so their figures are a day old at most
     * rather than as old as the last time someone pressed a button, then fills
     * in the history.
     */
    private void holdingsDay() {
        List<Runnable> syncs = new ArrayList<>();
        if (etoroSync.configured()) {
            syncs.add(() -> {
                EtoroSyncService.Result result = etoroSync.sync();
                log.info("Daily eToro sync: {} positions, {} kr", result.positions(), result.totalNok());
            });
        }
        if (bankSync.configured()) {
            syncs.add(() -> {
                for (BankSyncService.Result result : bankSync.syncAll()) {
                    log.info("Daily bank sync: {}, {} accounts, {} kr {}", result.bank(), result.accounts(),
                            result.totalNok(), result.notes());
                }
            });
        }
        runHoldingsDay(syncs, historySync::refresh);
    }

    /**
     * The holdings day's steps, in order. A failed sync is logged and the rest
     * still run: bad keys or a stall at one provider must not cost the other
     * accounts their day of history.
     */
    static void runHoldingsDay(List<Runnable> syncs, Runnable historyRefresh) {
        for (Runnable sync : syncs) {
            try {
                sync.run();
            } catch (RuntimeException e) {
                log.warn("Daily sync failed: {}", e.getMessage());
            }
        }
        historyRefresh.run();
    }

    /**
     * Runs {@code task} at {@code time} in market-local time, every day.
     *
     * <p>Rescheduled after each run rather than fixed-rate, so it stays correct
     * across daylight-saving transitions instead of drifting by an hour.
     */
    private void scheduleDaily(String name, LocalTime time, Runnable task) {
        long delaySeconds = secondsUntilNext(time);
        executor.schedule(() -> {
            guarded(name, task).run();
            scheduleDaily(name, time, task);
        }, delaySeconds, TimeUnit.SECONDS);
    }

    static long secondsUntilNext(LocalTime target) {
        ZonedDateTime now = ZonedDateTime.now(MARKET_ZONE);
        ZonedDateTime next = now.with(target);
        if (!next.isAfter(now)) {
            next = next.plusDays(1);
        }
        return Math.max(1, Duration.between(now, next).getSeconds());
    }

    private Runnable guarded(String name, Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                // Swallow, so a transient failure does not cancel the schedule.
                log.error("Job \"{}\" failed", name, e);
            }
        };
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
