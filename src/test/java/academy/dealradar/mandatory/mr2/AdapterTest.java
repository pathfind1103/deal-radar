package academy.dealradar.mandatory.mr2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderBAdapter;
import academy.dealradar.provider.ProviderCAdapter;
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

/** Обязательные тесты: адаптеры под три формата партнёров. */
@DisplayName("MR2. Адаптеры форматов")
class AdapterTest {

    private static final String PRODUCT_ID = "headphones-x";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Формат провайдера A превращается в Offer")
    void adapterAProducesOffer() throws IOException {
        ProviderAAdapter adapter = new ProviderAAdapter(objectMapper);

        String body = """
                {
                  "title": "Наушники X (a)",
                  "price": 749000,
                  "currency": "RUB",
                  "deliveryDays": 2,
                  "inStock": true,
                  "link": "https://partner-a.example/headphones-x"
                }
                """;

        List<Offer> offers = adapter.adapt(body, PRODUCT_ID, "provider-a");

        assertEquals(
                List.of(new Offer(
                        PRODUCT_ID,
                        "provider-a",
                        "Наушники X (a)",
                        new Money(749_000L, "RUB"),
                        URI.create("https://partner-a.example/headphones-x"),
                        true,
                        2)),
                offers);

        assertTrue(adapter.adapt("{}", PRODUCT_ID, "provider-a").isEmpty());

        assertThrows(IOException.class, () -> adapter.adapt("{\"title\":\"Наушники\"}", PRODUCT_ID, "provider-a"));
    }

    @Test
    @DisplayName("Формат провайдера B превращается в Offer")
    void adapterBProducesOffer() throws IOException {
        ProviderBAdapter adapter = new ProviderBAdapter(objectMapper);

        String body = """
                {
                  "items": [
                    {
                      "name": "Наушники X (b)",
                      "cost": {
                        "amount": 739000,
                        "currencyCode": "RUB"
                      },
                      "shipping": {
                        "days": 5
                      },
                      "available": true,
                      "url": "https://partner-b.example/headphones-x"
                    },
                    {
                      "name": "Наушники X (b, комплект)",
                      "cost": {
                        "amount": 2500000000,
                        "currencyCode": "USD"
                      },
                      "shipping": {
                        "days": 0
                      },
                      "available": false,
                      "url": "https://partner-b.example/headphones-x-set"
                    }
                  ]
                }
                """;

        List<Offer> offers = adapter.adapt(body, PRODUCT_ID, "provider-b");

        assertEquals(
                List.of(
                        new Offer(
                                PRODUCT_ID,
                                "provider-b",
                                "Наушники X (b)",
                                new Money(739_000L, "RUB"),
                                URI.create("https://partner-b.example/headphones-x"),
                                true,
                                5),
                        new Offer(
                                PRODUCT_ID,
                                "provider-b",
                                "Наушники X (b, комплект)",
                                new Money(2_500_000_000L, "USD"),
                                URI.create("https://partner-b.example/headphones-x-set"),
                                false,
                                0)),
                offers);

        assertTrue(adapter.adapt("{\"items\":[]}", PRODUCT_ID, "provider-b").isEmpty());
    }

    @Test
    @DisplayName("Формат провайдера C превращается в Offer")
    void adapterCProducesOffer() throws IOException {
        ProviderCAdapter adapter = new ProviderCAdapter(objectMapper);

        String body = """
                {
                  "offers": [
                    {
                      "caption": "Наушники X (c)",
                      "price_rub_minor": 739000,
                      "in_stock": true,
                      "delivery_days": 3,
                      "deeplink": "https://partner-c.example/headphones-x"
                    },
                    {
                      "caption": "Наушники X (c, акция)",
                      "price_rub_minor": 0,
                      "in_stock": false,
                      "delivery_days": 0,
                      "deeplink": "https://partner-c.example/headphones-x-sale"
                    }
                  ]
                }
                """;

        List<Offer> offers = adapter.adapt(body, PRODUCT_ID, "provider-c");

        assertEquals(
                List.of(
                        new Offer(
                                PRODUCT_ID,
                                "provider-c",
                                "Наушники X (c)",
                                new Money(739_000L, "RUB"),
                                URI.create("https://partner-c.example/headphones-x"),
                                true,
                                3),
                        new Offer(
                                PRODUCT_ID,
                                "provider-c",
                                "Наушники X (c, акция)",
                                new Money(0, "RUB"),
                                URI.create("https://partner-c.example/headphones-x-sale"),
                                false,
                                0)),
                offers);

        assertTrue(adapter.adapt("{\"offers\":[]}", PRODUCT_ID, "provider-c").isEmpty());
    }

    @Test
    @DisplayName("Битый JSON от провайдера не роняет программу")
    @Timeout(15)
    void invalidJsonDoesNotCrash() throws IOException {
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
                    },
                    {
                      "id": "provider-b",
                      "url": "http://localhost:%d/provider-b/offers?mode=invalid-json"
                    }
                  ],
                  "products": [
                    {
                      "id": "headphones-x",
                      "targetPriceMinor": 700000
                    }
                  ]
                }
                """.formatted(port, port));

            DealRadarService service = new DealRadarService(
                    new JsonConfigLoader(objectMapper),
                    new ProviderHttpClient(httpClient),
                    Map.of(
                            "provider-a", new ProviderAAdapter(objectMapper),
                            "provider-b", new ProviderBAdapter(objectMapper)),
                    new OfferSelector());

            var result = service.checkProduct(configPath, PRODUCT_ID);

            assertTrue(result.isSuccessful());
            assertEquals(1, result.successfulProviderCount());

            assertEquals(1, result.offers().size());
            assertEquals("provider-a", result.offers().getFirst().providerId());

            assertTrue(result.bestOffer().isPresent());
            assertEquals("provider-a", result.bestOffer().orElseThrow().providerId());

            assertEquals(1, result.providerErrors().size());
            assertEquals("provider-b", result.providerErrors().getFirst().providerId());
            assertTrue(result.providerErrors().getFirst().message().contains("Invalid response"));
        } finally {
            server.stop(0);

            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.shutdownNow();
            }
        }
    }
}
