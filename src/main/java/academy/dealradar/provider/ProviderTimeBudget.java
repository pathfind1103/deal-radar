package academy.dealradar.provider;

import java.util.concurrent.TimeUnit;

/** Учитывает суммарное время HTTP-запросов одного провайдера за один запуск. */
public class ProviderTimeBudget {

    private static final long MAX_BUDGET_MS = TimeUnit.NANOSECONDS.toMillis(Long.MAX_VALUE);

    private long remainingNanos;

    public ProviderTimeBudget(long budgetMs) {
        if (budgetMs <= 0 || budgetMs > MAX_BUDGET_MS) {
            throw new IllegalArgumentException(
                    "Provider time budget must be between 1 and %d ms".formatted(MAX_BUDGET_MS));
        }

        this.remainingNanos = TimeUnit.MILLISECONDS.toNanos(budgetMs);
    }

    public long remainingNanos() {
        return remainingNanos;
    }

    public boolean isExhausted() {
        return remainingNanos == 0;
    }

    public long attemptTimeoutNanos(long timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("Request timeout must be greater than zero");
        }

        return Math.min(remainingNanos, TimeUnit.MILLISECONDS.toNanos(timeoutMs));
    }

    public void consume(long elapsedNanos) {
        if (elapsedNanos < 0) {
            throw new IllegalArgumentException("Elapsed time must not be negative");
        }

        remainingNanos = Math.max(0L, remainingNanos - elapsedNanos);
    }
}
