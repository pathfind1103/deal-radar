package academy.dealradar.custom.mr3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.provider.ProviderTimeBudget;
import academy.dealradar.support.CliRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Проверяет общий бюджет через HTTP-клиент и настоящий запуск CLI. */
@DisplayName("Бюджет провайдера: HTTP, отчёты и коды возврата")
@Timeout(60)
class ProviderBudgetIntegrationTest {

    private static final List<String> PRODUCT_IDS = List.of("headphones-x", "laptop-pro", "coffee-machine");

    private static final String PROVIDER_A_RESPONSE = """
            {
              "title": "Test offer A",
              "price": 749000,
              "currency": "RUB",
              "deliveryDays": 2,
              "inStock": true,
              "link": "https://partner-a.example/offer"
            }
            """;

    private static final String PROVIDER_C_RESPONSE = """
            {
              "offers": [{
                "caption": "Test offer C",
                "price_rub_minor": 739000,
                "in_stock": true,
                "delivery_days": 3,
                "deeplink": "https://partner-c.example/offer"
              }]
            }
            """;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicInteger aRequests = new AtomicInteger();
    private final AtomicInteger cRequests = new AtomicInteger();
    private final CountDownLatch releaseBody = new CountDownLatch(1);

    private HttpServer server;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws IOException {
        server = MockPartnerServer.start(0);

        useHealthyProviderA();

        replaceHandler("provider-c", exchange -> {
            cRequests.incrementAndGet();
            respond(exchange, 200, PROVIDER_C_RESPONSE);
        });
    }

    @AfterEach
    void tearDown() {
        releaseBody.countDown();

        if (server != null) {
            server.stop(0);

            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.shutdownNow();
            }
        }
    }

    @ParameterizedTest(name = "Есть работающий источник: {0}, ожидаемый код: {1}")
    @CsvSource({"true, 0", "false, 1"})
    @DisplayName("Бюджет общий для товаров, пропуски сохраняются в отчёте, коды корректны")
    void sharedBudgetPreservesExitCodes(boolean healthyProviderPresent, int expectedExitCode) throws IOException {

        blockProviderA();

        List<ProviderConfig> providers = new ArrayList<>();
        providers.add(provider("provider-a"));

        if (healthyProviderPresent) {
            providers.add(provider("provider-c"));
        }

        Path configPath = writeConfig(2, providers);

        CliRunner.Result result = runCli(configPath, "--all", "--provider-budget-ms", "2000");

        assertEquals(expectedExitCode, result.exitCode(), result.toString());

        assertEquals(1, aRequests.get(), result.toString());
        assertEquals(healthyProviderPresent ? PRODUCT_IDS.size() : 0, cRequests.get(), result.toString());

        assertBudgetReport(readReport(), healthyProviderPresent);

        // Следующий запуск должен получить свежие бюджеты.
        releaseBody.countDown();
        useHealthyProviderA();

        CliRunner.Result nextRun = runCli(configPath, "--all", "--provider-budget-ms", "2000");

        assertEquals(0, nextRun.exitCode(), nextRun.toString());
        assertEquals(1 + PRODUCT_IDS.size(), aRequests.get(), nextRun.toString());
        assertEquals(healthyProviderPresent ? 2 * PRODUCT_IDS.size() : 0, cRequests.get(), nextRun.toString());

        JsonNode nextReport = readReport();
        assertEquals("success", nextReport.path("status").asText());
        assertEquals(PRODUCT_IDS.size(), nextReport.path("products").size());

        for (JsonNode product : nextReport.path("products")) {
            assertEquals(0, product.path("providerErrors").size());
            assertEquals(
                    healthyProviderPresent ? 2 : 1,
                    product.path("successfulProviderCount").intValue());
        }
    }

    @ParameterizedTest(name = "HTTP {0}")
    @ValueSource(ints = {429, 500})
    @DisplayName("Retry сохраняется при включённом бюджете")
    void retryStillWorksWithBudget(int firstStatus) throws IOException {
        replaceHandler("provider-a", exchange -> {
            int requestNumber = aRequests.incrementAndGet();

            if (requestNumber == 1) {
                respond(exchange, firstStatus, "{\"error\":\"temporary failure\"}");
            } else {
                respond(exchange, 200, PROVIDER_A_RESPONSE);
            }
        });

        ProviderTimeBudget budget = new ProviderTimeBudget(10_000);
        long initialBudget = budget.remainingNanos();

        try (HttpClient client = HttpClient.newHttpClient()) {
            String body = new ProviderHttpClient(client)
                    .fetchOffers(provider("provider-a"), PRODUCT_IDS.getFirst(), 5000, 2, budget);

            assertEquals(PROVIDER_A_RESPONSE, body);
        }

        assertEquals(2, aRequests.get());
        assertTrue(budget.remainingNanos() < initialBudget);
    }

    @Test
    @DisplayName("Остаток бюджета ограничивает чтение тела ответа")
    void remainingBudgetLimitsResponseBody() {
        blockProviderA();

        ProviderTimeBudget budget = new ProviderTimeBudget(6000);
        budget.consume(TimeUnit.MILLISECONDS.toNanos(4000));

        try (HttpClient client = HttpClient.newHttpClient()) {
            try {
                IOException failure = assertTimeout(
                        Duration.ofSeconds(5),
                        () -> assertThrows(
                                IOException.class,
                                () -> new ProviderHttpClient(client)
                                        .fetchOffers(
                                                provider("provider-a"), PRODUCT_IDS.getFirst(), 10_000, 2, budget)));

                assertTrue(failure.getMessage().contains("timed out"), failure.getMessage());
                assertTrue(budget.isExhausted());
                assertEquals(1, aRequests.get());
            } finally {
                releaseBody.countDown();
            }
        }
    }

    @ParameterizedTest(name = "Бюджет: {0}")
    @ValueSource(strings = {"0", "-1", "9223372036854775807", "abc"})
    @DisplayName("Некорректный бюджет возвращает код 2 до HTTP-запросов")
    void invalidBudgetReturnsUsageCode(String value) throws IOException {
        Path configPath = writeConfig(2, List.of(provider("provider-a")));

        CliRunner.Result result = runCli(configPath, "--all", "--provider-budget-ms", value);

        assertEquals(2, result.exitCode(), result.toString());
        assertEquals(0, aRequests.get(), result.toString());
        assertEquals(0, cRequests.get(), result.toString());
        assertFalse(Files.exists(tempDir.resolve("report.json")));
        assertFalse(Files.exists(tempDir.resolve("history.jsonl")));
    }

    @Test
    @DisplayName("Без общего бюджета провайдер запрашивается для каждого товара")
    void omittedBudgetPreservesPreviousBehavior() throws IOException {
        replaceHandler("provider-a", exchange -> {
            aRequests.incrementAndGet();
            respond(exchange, 500, "{\"error\":\"unavailable\"}");
        });

        Path configPath = writeConfig(0, List.of(provider("provider-a")));
        CliRunner.Result result = runCli(configPath, "--all");

        assertEquals(1, result.exitCode(), result.toString());
        assertEquals(PRODUCT_IDS.size(), aRequests.get(), result.toString());

        for (JsonNode product : readReport().path("products")) {
            JsonNode error = product.path("providerErrors").get(0);
            assertTrue(error.path("message").asText().contains("HTTP 500"));
        }
    }

    private void useHealthyProviderA() {
        replaceHandler("provider-a", exchange -> {
            aRequests.incrementAndGet();
            respond(exchange, 200, PROVIDER_A_RESPONSE);
        });
    }

    private void blockProviderA() {
        replaceHandler("provider-a", exchange -> {
            aRequests.incrementAndGet();
            byte[] bytes = PROVIDER_A_RESPONSE.getBytes(StandardCharsets.UTF_8);

            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, bytes.length);

                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes, 0, 1);
                    output.flush();

                    awaitBodyRelease();

                    output.write(bytes, 1, bytes.length - 1);
                }
            }
        });
    }

    private void awaitBodyRelease() throws IOException {
        try {
            if (!releaseBody.await(15, TimeUnit.SECONDS)) {
                throw new IOException("Test response body was not released");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Test server was interrupted", exception);
        }
    }

    private void replaceHandler(String providerId, HttpHandler handler) {
        String path = "/%s/offers".formatted(providerId);

        server.removeContext(path);
        server.createContext(path, handler);
    }

    private ProviderConfig provider(String providerId) {
        URI uri = URI.create(
                "http://127.0.0.1:%d/%s/offers".formatted(server.getAddress().getPort(), providerId));

        return new ProviderConfig(providerId, uri);
    }

    private Path writeConfig(int retryCount, List<ProviderConfig> providers) throws IOException {
        List<ProductConfig> products =
                PRODUCT_IDS.stream().map(id -> new ProductConfig(id, 0)).toList();

        AppConfig config = new AppConfig(10_000, retryCount, "RUB", providers, products);
        Path path = tempDir.resolve("config.json");

        objectMapper.writeValue(path.toFile(), config);

        return path;
    }

    private CliRunner.Result runCli(Path configPath, String... extraArguments) {
        List<String> arguments = new ArrayList<>(List.of(
                "--config", configPath.toString(),
                "--history-file", tempDir.resolve("history.jsonl").toString(),
                "--json-report", tempDir.resolve("report.json").toString()));

        arguments.addAll(List.of(extraArguments));

        return CliRunner.run(tempDir, null, arguments.toArray(String[]::new));
    }

    private JsonNode readReport() throws IOException {
        JsonNode report = objectMapper.readTree(Files.readString(tempDir.resolve("report.json")));

        assertNotNull(report);
        assertTrue(report.isObject());

        return report;
    }

    private static void assertBudgetReport(JsonNode report, boolean healthyProviderPresent) {
        assertEquals(
                healthyProviderPresent ? "success" : "failed",
                report.path("status").asText());

        JsonNode products = report.path("products");
        assertTrue(products.isArray());
        assertEquals(PRODUCT_IDS.size(), products.size());

        for (int index = 0; index < PRODUCT_IDS.size(); index++) {
            JsonNode product = products.get(index);

            assertEquals(PRODUCT_IDS.get(index), product.path("productId").asText());
            assertEquals(
                    healthyProviderPresent ? "success" : "failed",
                    product.path("status").asText());
            assertEquals(
                    healthyProviderPresent ? 1 : 0,
                    product.path("successfulProviderCount").intValue());

            JsonNode errors = product.path("providerErrors");
            assertEquals(1, errors.size());

            JsonNode error = errors.get(0);
            assertEquals("provider-a", error.path("providerId").asText());

            String message = error.path("message").asText();
            assertTrue(message.contains(index == 0 ? "timed out" : "budget exhausted"), message);

            if (healthyProviderPresent) {
                assertEquals(1, product.path("offers").size());
                assertEquals(
                        "provider-c",
                        product.path("bestOffer").path("providerId").asText());
            } else {
                assertEquals(0, product.path("offers").size());
                assertTrue(product.path("bestOffer").isNull());
            }
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

        try (exchange) {
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);

            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        }
    }
}
