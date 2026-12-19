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
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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
        if (config == null) {
            throw new IllegalArgumentException("App config must not be null");
        }

        if (productId == null || productId.isBlank()) {
            throw new UserInputException("Product ID must not be null or blank");
        }

        ProductConfig product = config.products().stream()
                .filter(candidate -> candidate.id().equals(productId))
                .findFirst()
                .orElseThrow(() -> new UserInputException("Unknown product: %s".formatted(productId)));

        List<Callable<List<Offer>>> tasks = createTasks(config, product.id());

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<List<Offer>>> futures = executor.invokeAll(tasks);

            return collectResults(product.id(), config, futures);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Product check was interrupted", exception);
        }
    }

    private List<Callable<List<Offer>>> createTasks(AppConfig config, String productId) {
        List<Callable<List<Offer>>> tasks = new ArrayList<>(config.providers().size());

        for (ProviderConfig provider : config.providers()) {
            ProviderAdapter adapter = requireAdapter(provider.id());

            tasks.add(() -> fetchProviderOffers(provider, adapter, productId, config));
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
            ProviderConfig provider, ProviderAdapter adapter, String productId, AppConfig config) throws IOException {

        LOG.info("Requesting offers for product '{}' from provider '{}'", productId, provider.id());

        String body = providerHttpClient.fetchOffers(provider, productId, config.timeoutMs(), config.retryCount());

        List<Offer> offers = adapter.adapt(body, productId, provider.id());

        LOG.info("Received {} offer(s) from provider '{}'", offers.size(), provider.id());

        return offers;
    }

    private ProductCheckResult collectResults(String productId, AppConfig config, List<Future<List<Offer>>> futures)
            throws InterruptedException {

        List<Offer> offers = new ArrayList<>();
        List<ProviderError> providerErrors = new ArrayList<>();
        int successfulProviderCount = 0;

        for (int index = 0; index < futures.size(); index++) {
            String providerId = config.providers().get(index).id();

            try {
                offers.addAll(futures.get(index).get());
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
