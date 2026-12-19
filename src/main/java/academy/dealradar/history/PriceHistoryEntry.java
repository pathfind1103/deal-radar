package academy.dealradar.history;

import academy.dealradar.model.Money;
import java.time.Instant;

/** Наблюдение лучшей цены товара в определённый момент времени. */
public record PriceHistoryEntry(Instant checkedAt, String productId, String providerId, Money price) {
    public PriceHistoryEntry {
        if (checkedAt == null) {
            throw new IllegalArgumentException("Check time must not be null");
        }

        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("Provider ID must not be null or blank");
        }

        if (price == null) {
            throw new IllegalArgumentException("History price must not be null");
        }
    }
}
