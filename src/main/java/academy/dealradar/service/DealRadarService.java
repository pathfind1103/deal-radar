package academy.dealradar.service;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.exception.UserInputException;
import academy.dealradar.model.Offer;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Загружает настройки, запрашивает предложения и выбирает лучшее. */
public class DealRadarService {

    private static final Logger LOG = LoggerFactory.getLogger(DealRadarService.class);
    private static final String SUPPORTED_PROVIDER_ID = "provider-a";

    private final JsonConfigLoader configLoader;
    private final ProviderHttpClient providerHttpClient;
    private final ProviderAAdapter providerAdapter;
    private final OfferSelector offerSelector;

    public DealRadarService(
            JsonConfigLoader configLoader,
            ProviderHttpClient providerHttpClient,
            ProviderAAdapter providerAdapter,
            OfferSelector offerSelector) {

        if (configLoader == null) {
            throw new IllegalArgumentException("Config loader must not be null");
        }

        if (providerHttpClient == null) {
            throw new IllegalArgumentException("Provider HTTP client must not be null");
        }

        if (providerAdapter == null) {
            throw new IllegalArgumentException("Provider adapter must not be null");
        }

        if (offerSelector == null) {
            throw new IllegalArgumentException("Offer selector must not be null");
        }

        this.configLoader = configLoader;
        this.providerHttpClient = providerHttpClient;
        this.providerAdapter = providerAdapter;
        this.offerSelector = offerSelector;
    }

    public Optional<Offer> findBest(Path configPath, String productId) throws IOException {
        if (productId == null || productId.isBlank()) {
            throw new UserInputException("Product ID must not be null or blank");
        }

        AppConfig config = configLoader.load(configPath);

        ProductConfig product = config.products().stream()
                .filter(candidate -> candidate.id().equals(productId))
                .findFirst()
                .orElseThrow(() -> new UserInputException("Unknown product: %s".formatted(productId)));

        if (config.providers().size() != 1) {
            throw new UserInputException("MR1 supports exactly one provider: provider-a");
        }

        ProviderConfig provider = config.providers().getFirst();

        if (!SUPPORTED_PROVIDER_ID.equals(provider.id())) {
            throw new UserInputException("Unsupported provider '%s': MR1 supports only '%s'"
                    .formatted(provider.id(), SUPPORTED_PROVIDER_ID));
        }

        LOG.info("Requesting offers for product '{}' from provider '{}'", product.id(), provider.id());

        String body = providerHttpClient.fetchOffers(provider, product.id(), config.timeoutMs());

        List<Offer> offers = providerAdapter.adapt(body, product.id(), provider.id());

        LOG.info("Received {} offer(s) from provider '{}'", offers.size(), provider.id());

        return offerSelector.selectBest(offers, config.currency());
    }
}
