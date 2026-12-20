package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.exception.UserInputException;
import academy.dealradar.model.Offer;
import academy.dealradar.model.ProductCheckResult;
import academy.dealradar.model.ProviderError;
import academy.dealradar.provider.ProviderAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.provider.ProviderTimeBudget;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Параллельно опрашивает провайдеров и собирает результат проверки товара. */
public class DealRadarService {

    private static final Logger LOG = LoggerFactory.getLogger(DealRadarService.class);

    private final JsonConfigLoader configLoader;
    private final ProviderHttpClient providerHttpClient;
    private final Map<String, ProviderAdapter> providerAdapters;
    private final OfferSelector offerSelector;

    public DealRadarService(
            JsonConfigLoader configLoader,
            ProviderHttpClient providerHttpClient,
            Map<String, ProviderAdapter> providerAdapters,
            OfferSelector offerSelector) {

        if (configLoader == null) {
            throw new IllegalArgumentException("Config loader must not be null");
        }

        if (providerHttpClient == null) {
            throw new IllegalArgumentException("Provider HTTP client must not be null");
        }

        if (providerAdapters == null || providerAdapters.isEmpty()) {
            throw new IllegalArgumentException("Provider adapters must not be null or empty");
        }

        if (offerSelector == null) {
            throw new IllegalArgumentException("Offer selector must not be null");
        }

        this.configLoader = configLoader;
        this.providerHttpClient = providerHttpClient;
        this.providerAdapters = Map.copyOf(providerAdapters);
        this.offerSelector = offerSelector;
    }

    public ProductCheckResult checkProduct(Path configPath, String productId) throws IOException {
        if (productId == null || productId.isBlank()) {
            throw new UserInputException("Product ID must not be null or blank");
        }

        AppConfig config = configLoader.load(configPath);

        return checkProduct(config, productId);
    }

    public ProductCheckResult checkProduct(AppConfig config, String productId) throws IOException {
        return checkProduct(config, productId, Map.of());
    }

    public ProductCheckResult checkProduct(
            AppConfig config, String productId, Map<String, ProviderTimeBudget> providerBudgets) throws IOException {

        if (config == null) {
            throw new IllegalArgumentException("App config must not be null");
        }

        if (productId == null || productId.isBlank()) {
            throw new UserInputException("Product ID must not be null or blank");
        }

        if (providerBudgets == null) {
            throw new IllegalArgumentException("Provider budgets must not be null");
        }

        ProductConfig product = config.products().stream()
                .filter(candidate -> candidate.id().equals(productId))
                .findFirst()
                .orElseThrow(() -> new UserInputException("Unknown product: %s".formatted(productId)));

        Map<String, Callable<List<Offer>>> tasks = createTasks(config, product.id(), providerBudgets);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<List<Offer>>> taskResults = executor.invokeAll(tasks.values());

            Map<String, Future<List<Offer>>> futures = new LinkedHashMap<>();
            int index = 0;

            for (String providerId : tasks.keySet()) {
                futures.put(providerId, taskResults.get(index));
                index++;
            }

            return collectResults(product.id(), config, futures);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Product check was interrupted", exception);
        }
    }

    private Map<String, Callable<List<Offer>>> createTasks(
            AppConfig config, String productId, Map<String, ProviderTimeBudget> providerBudgets) {

        Map<String, Callable<List<Offer>>> tasks = new LinkedHashMap<>();

        for (ProviderConfig provider : config.providers()) {
            ProviderAdapter adapter = requireAdapter(provider.id());
            @Nullable ProviderTimeBudget budget = providerBudgets.get(provider.id());

            if (budget != null && budget.isExhausted()) {
                continue;
            }

            tasks.put(provider.id(), () -> fetchProviderOffers(provider, adapter, productId, config, budget));
        }

        return tasks;
    }

    private ProviderAdapter requireAdapter(String providerId) {
        @Nullable ProviderAdapter adapter = providerAdapters.get(providerId);

        if (adapter == null) {
            throw new UserInputException("Unsupported provider: %s".formatted(providerId));
        }

        return adapter;
    }

    private List<Offer> fetchProviderOffers(
            ProviderConfig provider,
            ProviderAdapter adapter,
            String productId,
            AppConfig config,
            @Nullable ProviderTimeBudget budget)
            throws IOException {

        LOG.info("Requesting offers for product '{}' from provider '{}'", productId, provider.id());

        String body =
                providerHttpClient.fetchOffers(provider, productId, config.timeoutMs(), config.retryCount(), budget);

        List<Offer> offers = adapter.adapt(body, productId, provider.id());

        LOG.info("Received {} offer(s) from provider '{}'", offers.size(), provider.id());

        return offers;
    }

    private ProductCheckResult collectResults(
            String productId, AppConfig config, Map<String, Future<List<Offer>>> futures) throws InterruptedException {

        List<Offer> offers = new ArrayList<>();
        List<ProviderError> providerErrors = new ArrayList<>();
        int successfulProviderCount = 0;

        for (ProviderConfig provider : config.providers()) {
            String providerId = provider.id();
            @Nullable Future<List<Offer>> future = futures.get(providerId);

            if (future == null) {
                providerErrors.add(new ProviderError(
                        providerId,
                        "Total HTTP time budget exhausted for provider '%s'; request skipped".formatted(providerId)));
                continue;
            }

            try {
                offers.addAll(future.get());
                successfulProviderCount++;
            } catch (ExecutionException exception) {
                providerErrors.add(toProviderError(providerId, exception));
            }
        }

        return new ProductCheckResult(
                productId,
                offers,
                offerSelector.selectBest(offers, config.currency()),
                providerErrors,
                successfulProviderCount);
    }

    private static ProviderError toProviderError(String providerId, ExecutionException exception) {
        if (!(exception.getCause() instanceof IOException ioException)) {
            throw new IllegalStateException(
                    "Unexpected failure of provider '%s'".formatted(providerId), exception.getCause());
        }

        @Nullable String message = ioException.getMessage();

        if (message == null || message.isBlank()) {
            message = "Provider request failed";
        }

        LOG.debug("Provider '{}' failed", providerId, ioException);

        return new ProviderError(providerId, message);
    }
}
