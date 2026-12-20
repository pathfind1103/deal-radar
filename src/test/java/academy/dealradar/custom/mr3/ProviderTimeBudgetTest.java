package academy.dealradar.custom.mr3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.provider.ProviderTimeBudget;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Проверяет накопительный расход бюджета и его границы. */
@DisplayName("Общий бюджет времени провайдера")
class ProviderTimeBudgetTest {

    @Test
    @DisplayName("Расход накапливается, попытка ограничивается остатком")
    void accumulatedTimeLimitsNextAttempt() {
        ProviderTimeBudget budget = new ProviderTimeBudget(6000);

        assertFalse(budget.isExhausted());

        budget.consume(TimeUnit.MILLISECONDS.toNanos(1500));

        assertEquals(TimeUnit.MILLISECONDS.toNanos(4500), budget.remainingNanos());
        assertEquals(TimeUnit.MILLISECONDS.toNanos(2000), budget.attemptTimeoutNanos(2000));

        budget.consume(TimeUnit.MILLISECONDS.toNanos(4000));

        assertEquals(TimeUnit.MILLISECONDS.toNanos(500), budget.attemptTimeoutNanos(2000));

        budget.consume(Long.MAX_VALUE);

        assertTrue(budget.isExhausted());
        assertEquals(0L, budget.remainingNanos());
        assertEquals(0L, budget.attemptTimeoutNanos(2000));
    }

    @Test
    @DisplayName("Запросы короче миллисекунды тоже расходуют бюджет")
    void subMillisecondTimeIsNotLost() {
        ProviderTimeBudget budget = new ProviderTimeBudget(1);

        budget.consume(400_000);
        budget.consume(400_000);

        assertEquals(200_000L, budget.attemptTimeoutNanos(2));

        budget.consume(200_000);

        assertTrue(budget.isExhausted());
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MAX_VALUE})
    @DisplayName("Некорректный начальный бюджет отклоняется")
    void invalidBudgetIsRejected(long value) {
        assertThrows(IllegalArgumentException.class, () -> new ProviderTimeBudget(value));
    }

    @Test
    @DisplayName("Отрицательный расход и неположительный тайм-аут отклоняются")
    void invalidArgumentsAreRejected() {
        ProviderTimeBudget budget = new ProviderTimeBudget(1000);

        assertThrows(IllegalArgumentException.class, () -> budget.consume(-1));
        assertThrows(IllegalArgumentException.class, () -> budget.attemptTimeoutNanos(0));
        assertThrows(IllegalArgumentException.class, () -> budget.attemptTimeoutNanos(-1));

        assertEquals(TimeUnit.MILLISECONDS.toNanos(1000), budget.remainingNanos());
    }
}
