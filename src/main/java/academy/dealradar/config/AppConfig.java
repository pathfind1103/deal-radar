package academy.dealradar.config;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Настройки запросов, провайдеры и товары для проверки. */
public record AppConfig(
        long timeoutMs,
        int retryCount,
        String currency,
        List<ProviderConfig> providers,
        List<ProductConfig> products
) {
    public AppConfig {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs must be greater than zero");
        }

        if (retryCount < 0) {
            throw new IllegalArgumentException("retryCount must not be negative");
        }

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency must not be null or blank");
        }

        if (providers == null || providers.isEmpty()) {
            throw new IllegalArgumentException("Providers must not be null or empty");
        }

        if (products == null || products.isEmpty()) {
            throw new IllegalArgumentException("Products must not be null or empty");
        }

        validateProviders(providers);
        validateProducts(products);

        currency = currency.strip().toUpperCase(Locale.ROOT);
        providers = List.copyOf(providers);
        products = List.copyOf(products);
    }

    private static void validateProviders(List<ProviderConfig> providers) {
        Set<String> providerIds = new HashSet<>();

        for (ProviderConfig provider : providers) {
            if (provider == null) {
                throw new IllegalArgumentException("Providers must not contain null entries");
            }

            if (!providerIds.add(provider.id())) {
                throw new IllegalArgumentException("Duplicate provider ID: %s".formatted(provider.id()));
            }
        }
    }

    private static void validateProducts(List<ProductConfig> products) {
        Set<String> productIds = new HashSet<>();

        for (ProductConfig product : products) {
            if (product == null) {
                throw new IllegalArgumentException("Products must not contain null entries");
            }

            if (!productIds.add(product.id())) {
                throw new IllegalArgumentException("Duplicate product ID: %s".formatted(product.id()));
            }
        }
    }
}
