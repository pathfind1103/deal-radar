package academy.dealradar.mandatory.mr1;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.service.DealRadarService;
import academy.dealradar.service.OfferSelector;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Обязательные тесты: конфиг и первый провайдер. */
@DisplayName("MR1. Конфиг и один провайдер")
class ConfigAndProviderTest {

    private static final List<ProviderConfig> VALID_PROVIDERS =
            List.of(new ProviderConfig("provider-a", URI.create("http://localhost:8085/provider-a/offers")));

    private static final List<ProductConfig> VALID_PRODUCTS = List.of(new ProductConfig("headphones-x", 700_000L));

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Пустой список товаров или провайдеров отклоняется")
    void emptyProductsOrProvidersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new AppConfig(2000, 0, "RUB", VALID_PROVIDERS, List.of()));

        assertThrows(IllegalArgumentException.class, () -> new AppConfig(2000, 0, "RUB", List.of(), VALID_PRODUCTS));
    }

    @Test
    @DisplayName("timeoutMs <= 0 и retryCount < 0 отклоняются")
    void invalidTimeoutOrRetryIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new AppConfig(0, 0, "RUB", VALID_PROVIDERS, VALID_PRODUCTS));

        assertThrows(
                IllegalArgumentException.class, () -> new AppConfig(-1, 0, "RUB", VALID_PROVIDERS, VALID_PRODUCTS));

        assertThrows(
                IllegalArgumentException.class, () -> new AppConfig(2000, -1, "RUB", VALID_PROVIDERS, VALID_PRODUCTS));

        assertDoesNotThrow(() -> new AppConfig(1, 0, "RUB", VALID_PROVIDERS, VALID_PRODUCTS));
    }

    @Test
    @DisplayName("Отрицательная цена и пустая валюта отклоняются")
    void invalidMoneyIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Money(-1, "RUB"));
        assertThrows(IllegalArgumentException.class, () -> new Money(1, ""));
        assertThrows(IllegalArgumentException.class, () -> new Money(1, " "));
        assertThrows(IllegalArgumentException.class, () -> new ProductConfig("headphones-x", -1));

        assertDoesNotThrow(() -> new Money(0, "RUB"));
    }

    @Test
    @DisplayName("Запрос к одному провайдеру выполняется, ответ превращается в Offer")
    @Timeout(15)
    void singleProviderResponseBecomesOffer() throws IOException {
        HttpServer server = MockPartnerServer.start(0);

        try (HttpClient httpClient = HttpClient.newHttpClient()) {
            int port = server.getAddress().getPort();
            Path configPath = tempDir.resolve("config.json");

            Files.writeString(configPath, """
                {
                  "timeoutMs": 5000,
                  "retryCount": 0,
                  "currency": "RUB",
                  "providers": [
                    {
                      "id": "provider-a",
                      "url": "http://localhost:%d/provider-a/offers"
                    }
                  ],
                  "products": [
                    {
                      "id": "headphones-x",
                      "targetPriceMinor": 700000
                    }
                  ]
                }
                """.formatted(port));

            ObjectMapper objectMapper = new ObjectMapper();

            DealRadarService service = new DealRadarService(
                    new JsonConfigLoader(objectMapper),
                    new ProviderHttpClient(httpClient),
                    Map.of("provider-a", new ProviderAAdapter(objectMapper)),
                    new OfferSelector());

            var result = service.checkProduct(configPath, "headphones-x");

            assertTrue(result.isSuccessful());
            assertTrue(result.providerErrors().isEmpty());
            assertEquals(1, result.successfulProviderCount());
            assertEquals(1, result.offers().size());
            assertTrue(result.bestOffer().isPresent(), "Expected an offer from provider-a");

            Offer offer = result.bestOffer().orElseThrow();

            assertEquals("headphones-x", offer.productId());
            assertEquals("provider-a", offer.providerId());
            assertEquals("Наушники X (a)", offer.title());
            assertEquals(749_000L, offer.price().amountMinor());
            assertEquals("RUB", offer.price().currency());
            assertEquals(URI.create("https://partner-a.example/headphones-x"), offer.url());
            assertTrue(offer.available());
            assertEquals(2, offer.deliveryDays());
        } finally {
            server.stop(0);

            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.shutdownNow();
            }
        }
    }
}
