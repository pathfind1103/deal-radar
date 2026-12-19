package academy.dealradar.mandatory.mr2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.cli.DealRadarCommand;
import academy.dealradar.config.AppConfig;
import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.notification.FileNotifier;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderBAdapter;
import academy.dealradar.provider.ProviderCAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.report.ReportWriter;
import academy.dealradar.service.AlertService;
import academy.dealradar.service.DealRadarApplicationService;
import academy.dealradar.service.DealRadarService;
import academy.dealradar.service.OfferSelector;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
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
import picocli.CommandLine;

/** Обязательные тесты: устойчивость к отказам партнёров. */
@DisplayName("MR2. Устойчивость")
@Timeout(20)
class ResilienceTest {

    private static final String PRODUCT_ID = "headphones-x";

    private static final String PROVIDER_A_RESPONSE = """
            {
              "title": "Наушники X (a)",
              "price": 749000,
              "currency": "RUB",
              "deliveryDays": 2,
              "inStock": true,
              "link": "https://partner-a.example/headphones-x"
            }
            """;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private HttpServer server;
    private HttpClient httpClient;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws IOException {
        server = MockPartnerServer.start(0);
        httpClient = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);

        if (server.getExecutor() instanceof ExecutorService executor) {
            executor.shutdownNow();
        }

        httpClient.close();
    }

    @Test
    @DisplayName("Долгий ответ обрывается по timeout, остальные провайдеры обработаны")
    void slowProviderIsTimedOut() throws IOException {
        Path configPath = writeConfig(
                2000, 0, provider("provider-a", "ok"), provider("provider-b", "slow"), provider("provider-c", "ok"));

        var result = createService().checkProduct(configPath, PRODUCT_ID);

        assertTrue(result.isSuccessful());
        assertEquals(2, result.successfulProviderCount());

        assertEquals(
                List.of("provider-a", "provider-c"),
                result.offers().stream().map(offer -> offer.providerId()).toList());

        assertEquals("provider-c", result.bestOffer().orElseThrow().providerId());

        assertEquals(1, result.providerErrors().size());
        var error = result.providerErrors().getFirst();

        assertEquals("provider-b", error.providerId());
        assertTrue(error.message().contains("timed out"), error.message());
    }

    @Test
    @DisplayName("Retry: первый ответ 500, второй 200 — оффер попадает в результат")
    void retryRecoversFromServerError() throws IOException {
        AtomicInteger requests = new AtomicInteger();

        replaceHandler("provider-a", exchange -> {
            if (requests.incrementAndGet() == 1) {
                respond(exchange, 500, "{\"error\":\"temporary failure\"}");
            } else {
                respond(exchange, 200, PROVIDER_A_RESPONSE);
            }
        });

        Path configPath = writeConfig(5000, 1, provider("provider-a", "ok"));

        var result = createService().checkProduct(configPath, PRODUCT_ID);

        assertEquals(2, requests.get());
        assertTrue(result.isSuccessful());
        assertEquals(1, result.successfulProviderCount());
        assertTrue(result.providerErrors().isEmpty());

        assertEquals(1, result.offers().size());
        var bestOffer = result.bestOffer().orElseThrow();

        assertEquals("provider-a", bestOffer.providerId());
        assertEquals(749000L, bestOffer.price().amountMinor());
    }

    @Test
    @DisplayName("Ошибка 429 не теряется и попадает в отчёт")
    void tooManyRequestsIsReported() throws IOException {
        AtomicInteger requests = new AtomicInteger();

        replaceHandler("provider-b", exchange -> {
            requests.incrementAndGet();
            respond(exchange, 429, "{\"error\":\"too many requests\"}");
        });

        Path configPath = writeConfig(5000, 2, provider("provider-b", "ok"));

        var result = createService().checkProduct(configPath, PRODUCT_ID);

        assertEquals(3, requests.get());
        assertFalse(result.isSuccessful());
        assertEquals(0, result.successfulProviderCount());
        assertTrue(result.offers().isEmpty());
        assertTrue(result.bestOffer().isEmpty());

        assertEquals(1, result.providerErrors().size());
        var error = result.providerErrors().getFirst();

        assertEquals("provider-b", error.providerId());
        assertTrue(error.message().contains("HTTP 429"), error.message());
    }

    @Test
    @DisplayName("Деградация: A и C работают, B отвечает 500 — запуск успешен")
    void partialDegradationStillSucceeds() throws IOException {
        Path configPath = writeConfig(
                5000, 0, provider("provider-a", "ok"), provider("provider-b", "500"), provider("provider-c", "ok"));

        DealRadarService service = createService();
        var result = service.checkProduct(configPath, PRODUCT_ID);

        assertTrue(result.isSuccessful());
        assertEquals(2, result.successfulProviderCount());

        assertEquals(
                List.of("provider-a", "provider-c"),
                result.offers().stream().map(offer -> offer.providerId()).toList());

        assertEquals("provider-c", result.bestOffer().orElseThrow().providerId());

        assertEquals(1, result.providerErrors().size());
        assertEquals("provider-b", result.providerErrors().getFirst().providerId());
        assertTrue(result.providerErrors().getFirst().message().contains("HTTP 500"));

        StringWriter output = new StringWriter();
        StringWriter errors = new StringWriter();

        DealRadarApplicationService applicationService = new DealRadarApplicationService(
                new JsonConfigLoader(objectMapper),
                service,
                new PriceHistoryStore(objectMapper),
                new AlertService(),
                Clock.systemUTC());

        CommandLine command = new CommandLine(
                new DealRadarCommand(applicationService, new ReportWriter(objectMapper), new FileNotifier()));

        command.setOut(new PrintWriter(output));
        command.setErr(new PrintWriter(errors));

        int exitCode = command.execute(
                "--config", configPath.toString(),
                "--product", PRODUCT_ID,
                "--history-file", tempDir.resolve("history.jsonl").toString());

        assertEquals(0, exitCode);
        assertTrue(output.toString().contains("Провайдер: provider-c"));
        assertTrue(errors.toString().contains("provider-b"));
        assertTrue(errors.toString().contains("HTTP 500"));
    }

    @Test
    @DisplayName("Провайдеры опрашиваются параллельно, а не по очереди")
    void providersAreQueriedInParallel() throws IOException {
        CountDownLatch requestsStarted = new CountDownLatch(3);

        replaceHandler("provider-a", exchange -> respondTogether(exchange, requestsStarted, PROVIDER_A_RESPONSE));

        replaceHandler("provider-b", exchange -> respondTogether(exchange, requestsStarted, "{\"items\":[]}"));

        replaceHandler("provider-c", exchange -> respondTogether(exchange, requestsStarted, "{\"offers\":[]}"));

        Path configPath = writeConfig(
                15000, 0, provider("provider-a", "ok"), provider("provider-b", "ok"), provider("provider-c", "ok"));

        var result = createService().checkProduct(configPath, PRODUCT_ID);

        assertTrue(result.isSuccessful());
        assertEquals(3, result.successfulProviderCount());
        assertTrue(result.providerErrors().isEmpty());

        assertEquals(1, result.offers().size());
        assertEquals("provider-a", result.bestOffer().orElseThrow().providerId());
    }

    @Test
    @DisplayName("Timeout ограничивает чтение тела после получения заголовков")
    void responseBodyIsTimedOut() throws IOException {
        CountDownLatch firstChunkSent = new CountDownLatch(1);
        CountDownLatch releaseBody = new CountDownLatch(1);

        replaceHandler("provider-a", exchange -> {
            byte[] bytes = PROVIDER_A_RESPONSE.getBytes(StandardCharsets.UTF_8);

            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(200, bytes.length);

                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(bytes, 0, 1);
                    output.flush();
                    firstChunkSent.countDown();

                    try {
                        if (releaseBody.await(5, TimeUnit.SECONDS)) {
                            return;
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Test server was interrupted", exception);
                    }

                    output.write(bytes, 1, bytes.length - 1);
                }
            }
        });

        Path configPath = writeConfig(
                2000, 0, provider("provider-a", "ok"), provider("provider-b", "ok"), provider("provider-c", "ok"));

        try {
            var result = createService().checkProduct(configPath, PRODUCT_ID);

            assertEquals(0L, firstChunkSent.getCount());
            assertTrue(result.isSuccessful());
            assertEquals(2, result.successfulProviderCount());
            assertEquals(
                    List.of("provider-b", "provider-c"),
                    result.offers().stream().map(offer -> offer.providerId()).toList());

            assertEquals(1, result.providerErrors().size());

            var error = result.providerErrors().getFirst();
            assertEquals("provider-a", error.providerId());
            assertTrue(error.message().contains("timed out"), error.message());
        } finally {
            releaseBody.countDown();
        }
    }

    @ParameterizedTest(name = "HTTP {0}, retryCount={1}")
    @CsvSource({"400, 2", "404, 2", "500, 0"})
    @DisplayName("Неповторяемые ошибки и нулевой retryCount не вызывают повторов")
    void errorsAreNotRetried(int status, int retryCount) throws IOException {
        AtomicInteger requests = new AtomicInteger();

        replaceHandler("provider-a", exchange -> {
            if (requests.incrementAndGet() == 1) {
                respond(exchange, status, "{\"error\":\"request failed\"}");
            } else {
                respond(exchange, 200, PROVIDER_A_RESPONSE);
            }
        });

        Path configPath = writeConfig(5000, retryCount, provider("provider-a", "ok"));

        var result = createService().checkProduct(configPath, PRODUCT_ID);

        assertEquals(1, requests.get());
        assertFalse(result.isSuccessful());
        assertEquals(0, result.successfulProviderCount());
        assertTrue(result.offers().isEmpty());
        assertTrue(result.bestOffer().isEmpty());

        assertEquals(1, result.providerErrors().size());

        var error = result.providerErrors().getFirst();
        assertEquals("provider-a", error.providerId());
        assertTrue(error.message().contains("HTTP " + status), error.message());
    }

    private DealRadarService createService() {
        return new DealRadarService(
                new JsonConfigLoader(objectMapper),
                new ProviderHttpClient(httpClient),
                Map.of(
                        "provider-a", new ProviderAAdapter(objectMapper),
                        "provider-b", new ProviderBAdapter(objectMapper),
                        "provider-c", new ProviderCAdapter(objectMapper)),
                new OfferSelector());
    }

    private ProviderConfig provider(String providerId, String mode) {
        URI url = URI.create("http://127.0.0.1:%d/%s/offers?mode=%s"
                .formatted(server.getAddress().getPort(), providerId, mode));

        return new ProviderConfig(providerId, url);
    }

    private Path writeConfig(long timeoutMs, int retryCount, ProviderConfig... providers) throws IOException {
        AppConfig config = new AppConfig(
                timeoutMs, retryCount, "RUB", List.of(providers), List.of(new ProductConfig(PRODUCT_ID, 700000)));

        Path path = tempDir.resolve("config.json");
        objectMapper.writeValue(path.toFile(), config);

        return path;
    }

    private void replaceHandler(String providerId, HttpHandler handler) {
        String path = "/" + providerId + "/offers";

        server.removeContext(path);
        server.createContext(path, handler);
    }

    private static void respondTogether(HttpExchange exchange, CountDownLatch requestsStarted, String body)
            throws IOException {
        requestsStarted.countDown();

        try {
            if (!requestsStarted.await(5, TimeUnit.SECONDS)) {
                respond(exchange, 503, "{\"error\":\"requests did not overlap\"}");
                return;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Test server was interrupted", exception);
        }

        respond(exchange, 200, body);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
