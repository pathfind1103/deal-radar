package academy.dealradar.model;

import java.util.Locale;

public record Money(long amountMinor, String currency) {
    public Money {
        if (amountMinor < 0) {
            throw new IllegalArgumentException("Amount must not be negative");
        }

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency must not be null or blank");
        }

        currency = currency.strip().toUpperCase(Locale.ROOT);
    }
}
