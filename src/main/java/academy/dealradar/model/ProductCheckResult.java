package academy.dealradar.model;

import java.util.List;
import java.util.Optional;

/** Предложения, ошибки источников и итог проверки одного товара. */
public record ProductCheckResult(
        String productId,
        List<Offer> offers,
        Optional<Offer> bestOffer,
        List<ProviderError> providerErrors,
        int successfulProviderCount
) {
    public ProductCheckResult {
        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (offers == null) {
            throw new IllegalArgumentException("Offers must not be null");
        }

        if (bestOffer == null) {
            throw new IllegalArgumentException("Best offer optional must not be null");
        }

        if (providerErrors == null) {
            throw new IllegalArgumentException("Provider errors must not be null");
        }

        if (successfulProviderCount < 0) {
            throw new IllegalArgumentException("successfulProviderCount must not be negative");
        }

        offers = List.copyOf(offers);
        providerErrors = List.copyOf(providerErrors);
    }

    public boolean isSuccessful() {
        return successfulProviderCount > 0;
    }
}
