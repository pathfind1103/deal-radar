package academy.dealradar.config;

/** Товар для проверки и его целевая цена. */
public record ProductConfig(String id, long targetPriceMinor) {

    public ProductConfig {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (targetPriceMinor < 0) {
            throw new IllegalArgumentException("targetPriceMinor must not be negative");
        }
    }
}
