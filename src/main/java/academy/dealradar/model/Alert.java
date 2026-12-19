package academy.dealradar.model;

import org.jspecify.annotations.Nullable;

/** Алерт по текущей цене товара. */
public record Alert(
        Type type,
        String productId,
        String providerId,
        Money price,
        @Nullable Money previousPrice) {
    public Alert {
        if (type == null) {
            throw new IllegalArgumentException("Alert type must not be null");
        }

        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("Provider ID must not be null or blank");
        }

        if (price == null) {
            throw new IllegalArgumentException("Alert price must not be null");
        }

        validatePreviousPrice(type, price, previousPrice);
    }

    private static void validatePreviousPrice(Type type, Money price, @Nullable Money previousPrice) {
        if (type == Type.TARGET_PRICE_REACHED) {
            if (previousPrice != null) {
                throw new IllegalArgumentException("Target price alert must not contain a previous price");
            }

            return;
        }

        if (previousPrice == null) {
            throw new IllegalArgumentException("Price drop alert must contain a previous price");
        }

        if (!price.currency().equals(previousPrice.currency())) {
            throw new IllegalArgumentException("Current and previous prices must have the same currency");
        }

        if (price.amountMinor() >= previousPrice.amountMinor()) {
            throw new IllegalArgumentException("Current price must be lower than the previous price");
        }
    }

    public enum Type {
        TARGET_PRICE_REACHED("target_price_reached"),
        PRICE_DROP("price_drop");

        private final String code;

        Type(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
