package academy.dealradar.model;

import java.net.URI;

public record Offer(
        String productId,
        String providerId,
        String title,
        Money price,
        URI url,
        boolean available,
        int deliveryDays
) {
    public Offer {
        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("Provider ID must not be null or blank");
        }

        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Offer title must not be null or blank");
        }

        if (price == null) {
            throw new IllegalArgumentException("Offer price must not be null");
        }

        if (url == null || !url.isAbsolute()) {
            throw new IllegalArgumentException("Offer URL must be absolute");
        }

        if (deliveryDays < 0) {
            throw new IllegalArgumentException("Delivery days must not be negative");
        }
    }
}
