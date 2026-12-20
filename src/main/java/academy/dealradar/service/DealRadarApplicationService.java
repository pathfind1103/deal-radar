package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.exception.UserInputException;
import academy.dealradar.history.PriceHistoryEntry;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.model.Alert;
import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import academy.dealradar.model.ProductCheckResult;
import academy.dealradar.model.RunReport;
import academy.dealradar.provider.ProviderTimeBudget;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Организует проверку товаров, формирование алертов и обновление истории цен. */
public class DealRadarApplicationService {

    private final JsonConfigLoader configLoader;
    private final DealRadarService dealRadarService;
    private final PriceHistoryStore historyStore;
    private final AlertService alertService;
    private final Clock clock;

    public DealRadarApplicationService(
            JsonConfigLoader configLoader,
            DealRadarService dealRadarService,
            PriceHistoryStore historyStore,
            AlertService alertService,
            Clock clock) {

        if (configLoader == null) {
            throw new IllegalArgumentException("Config loader must not be null");
        }

        if (dealRadarService == null) {
            throw new IllegalArgumentException("Deal Radar service must not be null");
        }

        if (historyStore == null) {
            throw new IllegalArgumentException("History store must not be null");
        }

        if (alertService == null) {
            throw new IllegalArgumentException("Alert service must not be null");
        }

        if (clock == null) {
            throw new IllegalArgumentException("Clock must not be null");
        }

        this.configLoader = configLoader;
        this.dealRadarService = dealRadarService;
        this.historyStore = historyStore;
        this.alertService = alertService;
        this.clock = clock;
    }

    public RunReport checkProduct(Path configPath, String productId, Path historyPath) throws IOException {
        return checkProduct(configPath, productId, historyPath, null);
    }

    public RunReport checkProduct(Path configPath, String productId, Path historyPath, @Nullable Long providerBudgetMs)
            throws IOException {

        if (productId == null || productId.isBlank()) {
            throw new UserInputException("Product ID must not be null or blank");
        }

        return check(configPath, productId, historyPath, providerBudgetMs);
    }

    public RunReport checkAll(Path configPath, Path historyPath) throws IOException {
        return checkAll(configPath, historyPath, null);
    }

    public RunReport checkAll(Path configPath, Path historyPath, @Nullable Long providerBudgetMs) throws IOException {

        return check(configPath, null, historyPath, providerBudgetMs);
    }

    private RunReport check(
            Path configPath, @Nullable String productId, Path historyPath, @Nullable Long providerBudgetMs)
            throws IOException {

        if (historyPath == null) {
            throw new IllegalArgumentException("History path must not be null");
        }

        Instant generatedAt = clock.instant();
        AppConfig config = configLoader.load(configPath);
        List<ProductConfig> products = selectProducts(config, productId);

        Map<String, ProviderTimeBudget> providerBudgets = createProviderBudgets(config, providerBudgetMs);
        Map<String, Money> previousPrices = historyStore.readLatestPrices(historyPath, config.currency());

        List<ProductCheckResult> results = new ArrayList<>(products.size());
        List<Alert> alerts = new ArrayList<>();
        List<PriceHistoryEntry> historyEntries = new ArrayList<>(products.size());

        for (ProductConfig product : products) {
            ProductCheckResult result = dealRadarService.checkProduct(config, product.id(), providerBudgets);

            results.add(result);

            if (result.bestOffer().isEmpty()) {
                continue;
            }

            Offer bestOffer = result.bestOffer().orElseThrow();
            @Nullable Money previousPrice = previousPrices.get(product.id());

            alerts.addAll(alertService.createAlerts(product, bestOffer, previousPrice));

            historyEntries.add(
                    new PriceHistoryEntry(clock.instant(), product.id(), bestOffer.providerId(), bestOffer.price()));
        }

        RunReport report = new RunReport(generatedAt, results, alerts);

        historyStore.append(historyPath, historyEntries);

        return report;
    }

    private static Map<String, ProviderTimeBudget> createProviderBudgets(
            AppConfig config, @Nullable Long providerBudgetMs) {

        if (providerBudgetMs == null) {
            return Map.of();
        }

        Map<String, ProviderTimeBudget> budgets = new HashMap<>();

        try {
            for (ProviderConfig provider : config.providers()) {
                budgets.put(provider.id(), new ProviderTimeBudget(providerBudgetMs));
            }
        } catch (IllegalArgumentException exception) {
            throw new UserInputException(
                    "Invalid provider time budget: %s".formatted(exception.getMessage()), exception);
        }

        return Map.copyOf(budgets);
    }

    private static List<ProductConfig> selectProducts(AppConfig config, @Nullable String productId) {
        if (productId == null) {
            return config.products();
        }

        ProductConfig product = config.products().stream()
                .filter(candidate -> candidate.id().equals(productId))
                .findFirst()
                .orElseThrow(() -> new UserInputException("Unknown product: %s".formatted(productId)));

        return List.of(product);
    }
}
