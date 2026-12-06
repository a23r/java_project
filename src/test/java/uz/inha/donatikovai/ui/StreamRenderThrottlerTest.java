package uz.inha.donatikovai.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StreamRenderThrottlerTest {

    @Test
    void coalescesRapidCallsIntoLeadingAndTrailingRender() {
        AtomicLong clockNanos = new AtomicLong(1_000_000_000L);
        FakeScheduler scheduler = new FakeScheduler();
        AtomicInteger renderCount = new AtomicInteger();

        StreamRenderThrottler throttler = new StreamRenderThrottler(
                TimeUnit.MILLISECONDS.toNanos(50),
                renderCount::incrementAndGet,
                clockNanos::get,
                scheduler
        );

        // First token renders immediately (leading edge).
        throttler.requestRender();
        assertEquals(1, renderCount.get());
        assertEquals(0, scheduler.scheduledCount());

        // Rapid tokens inside the 50 ms window schedule a single trailing render.
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(10));
        throttler.requestRender();
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(10));
        throttler.requestRender();
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(10));
        throttler.requestRender();

        assertEquals(1, renderCount.get());
        assertEquals(1, scheduler.scheduledCount());
        assertEquals(40L, scheduler.lastDelayMs());

        // Firing the scheduled task renders once for all coalesced tokens.
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(30));
        scheduler.fireLast();
        assertEquals(2, renderCount.get());

        // After the interval elapses, next request executes immediately again.
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(60));
        throttler.requestRender();
        assertEquals(3, renderCount.get());
    }

    @Test
    void flushNowCancelsPendingTimerAndRendersImmediately() {
        AtomicLong clockNanos = new AtomicLong(5_000_000_000L);
        FakeScheduler scheduler = new FakeScheduler();
        AtomicInteger renderCount = new AtomicInteger();

        StreamRenderThrottler throttler = new StreamRenderThrottler(
                TimeUnit.MILLISECONDS.toNanos(50),
                renderCount::incrementAndGet,
                clockNanos::get,
                scheduler
        );

        throttler.requestRender();
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(10));
        throttler.requestRender();
        assertEquals(1, renderCount.get());
        assertEquals(1, scheduler.activeTaskCount());

        throttler.flushNow();
        assertEquals(2, renderCount.get());
        assertEquals(0, scheduler.activeTaskCount());

        // Firing an already-cancelled handle must be a no-op.
        scheduler.fireLast();
        assertEquals(2, renderCount.get());
    }

    @Test
    void cancelDiscardsPendingRenderAndResetsLeadingEdge() {
        AtomicLong clockNanos = new AtomicLong(10_000_000_000L);
        FakeScheduler scheduler = new FakeScheduler();
        AtomicInteger renderCount = new AtomicInteger();

        StreamRenderThrottler throttler = new StreamRenderThrottler(
                TimeUnit.MILLISECONDS.toNanos(50),
                renderCount::incrementAndGet,
                clockNanos::get,
                scheduler
        );

        throttler.requestRender();
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(5));
        throttler.requestRender();
        assertEquals(1, renderCount.get());
        assertEquals(1, scheduler.activeTaskCount());

        throttler.cancel();
        assertEquals(0, scheduler.activeTaskCount());
        scheduler.fireLast();
        assertEquals(1, renderCount.get());

        // New stream within 50 ms should still trigger a leading-edge render after cancel().
        clockNanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(5));
        throttler.requestRender();
        assertEquals(2, renderCount.get());
    }

    private static final class FakeScheduler implements StreamRenderThrottler.Scheduler {
        private final List<ScheduledEntry> entries = new ArrayList<>();

        @Override
        public Runnable schedule(long delayMs, Runnable task) {
            ScheduledEntry entry = new ScheduledEntry(delayMs, task);
            entries.add(entry);
            return () -> entry.cancelled = true;
        }

        int scheduledCount() {
            return entries.size();
        }

        long activeTaskCount() {
            return entries.stream().filter(e -> !e.cancelled && !e.fired).count();
        }

        long lastDelayMs() {
            return entries.get(entries.size() - 1).delayMs;
        }

        void fireLast() {
            ScheduledEntry entry = entries.get(entries.size() - 1);
            if (!entry.cancelled && !entry.fired) {
                entry.fired = true;
                entry.task.run();
            }
        }

        private static final class ScheduledEntry {
            final long delayMs;
            final Runnable task;
            boolean cancelled;
            boolean fired;

            ScheduledEntry(long delayMs, Runnable task) {
                this.delayMs = delayMs;
                this.task = task;
            }
        }
    }
}
