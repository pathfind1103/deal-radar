package academy.dealradar.model;

import java.time.Instant;
import java.util.List;

/** Общий результат проверки выбранных товаров и сформированные алерты. */
public record RunReport(Instant generatedAt, List<ProductCheckResult> products, List<Alert> alerts) {
    public RunReport {
        if (generatedAt == null) {
            throw new IllegalArgumentException("Report time must not be null");
        }

        if (products == null || products.isEmpty()) {
            throw new IllegalArgumentException("Product results must not be null or empty");
        }

        if (alerts == null) {
            throw new IllegalArgumentException("Alerts must not be null");
        }

        products = List.copyOf(products);
        alerts = List.copyOf(alerts);
    }

    public boolean isSuccessful() {
        return products.stream().allMatch(ProductCheckResult::isSuccessful);
    }

    public String status() {
        return isSuccessful() ? "success" : "failed";
    }
}
