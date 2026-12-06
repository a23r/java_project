package uz.inha.donatikovai.ui;

import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Leading-plus-trailing edge throttler for coalescing high-frequency streaming Markdown renders.
 *
 * <p>Designed to keep UI updates smooth on the JavaFX Application Thread without spawning extra
 * background threads, while accepting injectable clock and scheduler primitives for deterministic
 * headless unit testing.</p>
 */
public final class StreamRenderThrottler {

    public static final long DEFAULT_INTERVAL_MS = 50L;

    @FunctionalInterface
    interface Scheduler {
        Runnable schedule(long delayMs, Runnable task);
    }

    private final long intervalNanos;
    private final Runnable renderAction;
    private final LongSupplier nanoClock;
    private final Scheduler scheduler;

    private boolean hasRendered;
    private boolean dirty;
    private long lastRenderNanos;
    private Runnable pendingCancelHandle;

    StreamRenderThrottler(long intervalNanos, Runnable renderAction, LongSupplier nanoClock, Scheduler scheduler) {
        if (intervalNanos <= 0L) {
            throw new IllegalArgumentException("intervalNanos must be positive, got: " + intervalNanos);
        }
        this.intervalNanos = intervalNanos;
        this.renderAction = Objects.requireNonNull(renderAction, "renderAction must not be null");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock must not be null");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler must not be null");
    }

    /**
     * Creates a throttler backed by JavaFX {@link PauseTransition} so all callbacks execute on
     * the JavaFX Application Thread.
     */
    public static StreamRenderThrottler forFx(long intervalMs, Runnable renderAction) {
        long safeIntervalMs = Math.max(1L, intervalMs);
        return new StreamRenderThrottler(
                TimeUnit.MILLISECONDS.toNanos(safeIntervalMs),
                renderAction,
                System::nanoTime,
                (delayMs, task) -> {
                    PauseTransition timer = new PauseTransition(Duration.millis(Math.max(1L, delayMs)));
                    timer.setOnFinished(event -> task.run());
                    timer.playFromStart();
                    return timer::stop;
                }
        );
    }

    /**
     * Requests a render. Executes immediately on the first call or if at least {@code intervalNanos}
     * has elapsed since the previous render; otherwise marks state dirty and schedules a single
     * trailing render for the remainder of the interval.
     */
    public void requestRender() {
        long now = nanoClock.getAsLong();
        long elapsed = now - lastRenderNanos;

        if (!hasRendered || elapsed >= intervalNanos) {
            cancelPendingTimer();
            dirty = false;
            hasRendered = true;
            lastRenderNanos = now;
            renderAction.run();
            return;
        }

        dirty = true;
        if (pendingCancelHandle == null) {
            long remainingNanos = Math.max(1L, intervalNanos - elapsed);
            long delayMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
            pendingCancelHandle = scheduler.schedule(delayMs, this::onScheduledTimerFired);
        }
    }

    /**
     * Cancels any pending scheduled render and invokes the render action immediately.
     */
    public void flushNow() {
        cancelPendingTimer();
        dirty = false;
        hasRendered = true;
        lastRenderNanos = nanoClock.getAsLong();
        renderAction.run();
    }

    /**
     * Cancels any pending scheduled render and resets leading-edge state for the next stream.
     */
    public void cancel() {
        cancelPendingTimer();
        dirty = false;
        hasRendered = false;
    }

    private void onScheduledTimerFired() {
        pendingCancelHandle = null;
        if (!dirty) {
            return;
        }
        dirty = false;
        hasRendered = true;
        lastRenderNanos = nanoClock.getAsLong();
        renderAction.run();
    }

    private void cancelPendingTimer() {
        if (pendingCancelHandle != null) {
            pendingCancelHandle.run();
            pendingCancelHandle = null;
        }
    }
}
