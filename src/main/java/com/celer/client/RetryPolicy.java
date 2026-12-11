package com.celer.client;

import java.util.Random;
import java.util.concurrent.Callable;

/**
 * Retransmission with exponential backoff and random jitter.
 *
 * <p>Attempt k (k = 1..maxRetries) waits {@code min(initialDelay * 2^(k-1), maxDelay) + U(-jitter, +jitter)}
 * milliseconds before running again. The jitter spreads the retries of independent clients so that they do not
 * hit the network in the same instant after a common failure.
 */
public final class RetryPolicy {

    /** Abstraction of the waiting step, replaced in tests by a recorder that does not sleep. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final int maxRetries;
    private final long initialDelayMs;
    private final long maxDelayMs;
    private final long jitterMs;
    private final Random random;
    private final Sleeper sleeper;
    private int lastAttempts;

    public RetryPolicy(int maxRetries, long initialDelayMs) {
        this(maxRetries, initialDelayMs, 8000, 100, new Random(), Thread::sleep);
    }

    public RetryPolicy(int maxRetries, long initialDelayMs, long maxDelayMs, long jitterMs, Random random, Sleeper sleeper) {
        this.maxRetries = maxRetries;
        this.initialDelayMs = initialDelayMs;
        this.maxDelayMs = maxDelayMs;
        this.jitterMs = jitterMs;
        this.random = random;
        this.sleeper = sleeper;
    }

    public CommandResult execute(Callable<CommandResult> operation) {
        CommandResult lastResult = null;
        for (int attempt = 1; attempt <= maxRetries + 1; attempt++) {
            lastAttempts = attempt;
            lastResult = attempt(operation);
            if (lastResult.success() || attempt > maxRetries) {
                return lastResult;
            }
            try {
                sleeper.sleep(delayBeforeRetry(attempt));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return lastResult;
            }
        }
        return lastResult;
    }

    /** Number of attempts made by the last call to {@link #execute}. */
    public int lastAttempts() {
        return lastAttempts;
    }

    /** Waiting time before retry number {@code retry} (1-based). */
    long delayBeforeRetry(int retry) {
        long base = Math.min(initialDelayMs << (retry - 1), maxDelayMs);
        long jitter = jitterMs == 0 ? 0 : (long) (random.nextDouble() * 2 * jitterMs) - jitterMs;
        return Math.max(0, base + jitter);
    }

    private static CommandResult attempt(Callable<CommandResult> operation) {
        try {
            return operation.call();
        } catch (Exception failure) {
            return CommandResult.failure("RETRY_OPERATION", failure.getMessage(), 0, CommandResult.NO_RESPONSE);
        }
    }
}
