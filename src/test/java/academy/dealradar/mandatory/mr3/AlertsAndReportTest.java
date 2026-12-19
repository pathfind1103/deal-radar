package academy.dealradar.mandatory.mr3;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.config.AppConfig;
import academy.dealradar.config.ProductConfig;
import academy.dealradar.config.ProviderConfig;
import academy.dealradar.history.PriceHistoryEntry;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.model.Money;
import academy.dealradar.support.CliRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Обязательные тесты: алерты, история цен, отчёты и коды возврата. */
@DisplayName("MR3. Алерты, история, отчёты")
@Timeout(60)
class AlertsAndReportTest {

    private static final String PRODUCT_ID = "headphones-x";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private HttpServer server;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws IOException {
        server = MockPartnerServer.start(0);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);

            if (server.getExecutor() instanceof ExecutorService executor) {
                executor.shutdownNow();
            }
        }
    }

    @Test
    @DisplayName("Цена не выше целевой поднимает алерт target_price_reached")
    void targetPriceAlertIsRaised() throws IOException {
        Path configPath = writeConfig(List.of(new ProductConfig(PRODUCT_ID, 749_000)), provider("provider-a", "ok"));
        Path reportPath = tempDir.resolve("report.json");

        assertExitCode(0, runCli(configPath, "--product", PRODUCT_ID, "--json-report", reportPath.toString()));

        JsonNode report = readReport(reportPath);
        JsonNode alerts = report.path("alerts");

        assertTrue(alerts.isArray());
        assertEquals(1, alerts.size());

        JsonNode alert = alerts.get(0);
        assertEquals("target_price_reached", alert.path("type").asText());
        assertEquals(PRODUCT_ID, alert.path("productId").asText());
        assertEquals("provider-a", alert.path("providerId").asText());
        assertEquals(749_000L, alert.path("price").path("amountMinor").longValue());
        assertEquals("RUB", alert.path("price").path("currency").asText());
        assertTrue(alert.path("previousPrice").isNull());

        JsonNode product = findProduct(report, PRODUCT_ID);
        assertTrue(product.path("providerErrors").isArray());
        assertEquals(0, product.path("providerErrors").size());
    }

    @Test
    @DisplayName("Цена ниже предыдущей поднимает алерт price_drop")
    void priceDropAlertIsRaised() throws IOException {
        Path configPath = writeConfig(List.of(new ProductConfig(PRODUCT_ID, 0)), provider("provider-a", "ok"));
        Path reportPath = tempDir.resolve("report.json");

        assertExitCode(0, runCli(configPath, "--product", PRODUCT_ID, "--json-report", reportPath.toString()));

        assertEquals(0, readReport(reportPath).path("alerts").size());

        configPath = writeConfig(List.of(new ProductConfig(PRODUCT_ID, 0)), provider("provider-c", "ok"));

        assertExitCode(0, runCli(configPath, "--product", PRODUCT_ID, "--json-report", reportPath.toString()));

        JsonNode alerts = readReport(reportPath).path("alerts");
        assertEquals(1, alerts.size());

        JsonNode alert = alerts.get(0);
        assertEquals("price_drop", alert.path("type").asText());
        assertEquals(PRODUCT_ID, alert.path("productId").asText());
        assertEquals("provider-c", alert.path("providerId").asText());
        assertEquals(739_000L, alert.path("price").path("amountMinor").longValue());
        assertEquals(749_000L, alert.path("previousPrice").path("amountMinor").longValue());
        assertEquals("RUB", alert.path("previousPrice").path("currency").asText());

        PriceHistoryStore store = new PriceHistoryStore(objectMapper);
        assertEquals(
                new Money(739_000, "RUB"),
                store.readLatestPrices(tempDir.resolve("history.jsonl"), "RUB").get(PRODUCT_ID));
    }

    @Test
    @DisplayName("История цен создаётся, дополняется и отдаёт предыдущую лучшую цену")
    void priceHistoryIsPersisted() throws IOException {
        PriceHistoryStore store = new PriceHistoryStore(objectMapper);
        Path historyPath = tempDir.resolve("history.jsonl");
        Instant time = Instant.parse("2026-01-01T10:00:00Z");

        assertTrue(store.readLatestPrices(historyPath, "RUB").isEmpty());
        assertFalse(Files.exists(historyPath));

        store.append(
                historyPath, List.of(new PriceHistoryEntry(time, PRODUCT_ID, "provider-a", new Money(750_000, "RUB"))));

        assertTrue(Files.isRegularFile(historyPath));
        String firstLine = Files.readAllLines(historyPath).getFirst();

        assertEquals(
                new Money(750_000, "RUB"),
                store.readLatestPrices(historyPath, "RUB").get(PRODUCT_ID));

        store.append(
                historyPath,
                List.of(
                        new PriceHistoryEntry(
                                time.plusSeconds(60), PRODUCT_ID, "provider-c", new Money(780_000, "RUB")),
                        new PriceHistoryEntry(
                                time.plusSeconds(120), PRODUCT_ID, "provider-a", new Money(10_000, "USD"))));

        List<String> lines = Files.readAllLines(historyPath);
        assertEquals(3, lines.size());
        assertEquals(firstLine, lines.getFirst());

        assertEquals(
                new Money(780_000, "RUB"),
                store.readLatestPrices(historyPath, "RUB").get(PRODUCT_ID));
        assertEquals(
                new Money(10_000, "USD"),
                store.readLatestPrices(historyPath, "USD").get(PRODUCT_ID));
        assertTrue(store.readLatestPrices(historyPath, "EUR").isEmpty());
    }

    @Test
    @DisplayName("JSON-отчёт содержит все обязательные поля")
    void jsonReportIsComplete() throws IOException {
        Path configPath = writeConfig(
                List.of(
                        new ProductConfig(PRODUCT_ID, 700_000),
                        new ProductConfig("laptop-pro", 0),
                        new ProductConfig("coffee-machine", 3_500_000)),
                provider("provider-a", "ok"),
                provider("provider-b", "500"),
                provider("provider-c", "ok"));

        Path jsonPath = tempDir.resolve("report.json");
        Path markdownPath = tempDir.resolve("report.md");

        assertExitCode(
                0,
                runCli(
                        configPath,
                        "--all",
                        "--json-report",
                        jsonPath.toString(),
                        "--markdown-report",
                        markdownPath.toString()));

        JsonNode report = readReport(jsonPath);
        assertDoesNotThrow(() -> Instant.parse(report.path("generatedAt").asText()));
        assertEquals("success", report.path("status").asText());
        assertTrue(report.path("products").isArray());
        assertEquals(3, report.path("products").size());

        for (String id : List.of(PRODUCT_ID, "laptop-pro", "coffee-machine")) {
            assertSuccessfulProduct(findProduct(report, id));
        }

        JsonNode bestOffer = findProduct(report, PRODUCT_ID).path("bestOffer");
        assertEquals("provider-c", bestOffer.path("providerId").asText());
        assertEquals(739_000L, bestOffer.path("price").path("amountMinor").longValue());

        JsonNode alerts = report.path("alerts");
        assertTrue(alerts.isArray());
        assertEquals(1, alerts.size());
        assertEquals("target_price_reached", alerts.get(0).path("type").asText());
        assertEquals("coffee-machine", alerts.get(0).path("productId").asText());

        String markdown = Files.readString(markdownPath);
        assertTrue(markdown.contains(PRODUCT_ID));
        assertTrue(markdown.contains("laptop-pro"));
        assertTrue(markdown.contains("coffee-machine"));
        assertTrue(markdown.contains("7390.00 RUB"));
        assertTrue(markdown.contains("HTTP 500"));
        assertTrue(markdown.contains("target_price_reached"));
    }

    @Test
    @DisplayName("Алерт с --notify-file: файл создан или дополнен, в нём товар, цена и провайдер")
    void notificationFileIsWritten() throws IOException {
        Path configPath = writeConfig(List.of(new ProductConfig(PRODUCT_ID, 749_000)), provider("provider-a", "ok"));
        Path notifyPath = tempDir.resolve("notifications/alerts.log");

        assertExitCode(0, runCli(configPath, "--product", PRODUCT_ID, "--notify-file", notifyPath.toString()));

        assertTrue(Files.isRegularFile(notifyPath));
        List<String> firstLines = Files.readAllLines(notifyPath);
        assertEquals(1, firstLines.size());

        assertExitCode(0, runCli(configPath, "--product", PRODUCT_ID, "--notify-file", notifyPath.toString()));

        List<String> lines = Files.readAllLines(notifyPath);
        assertEquals(2, lines.size());
        assertEquals(firstLines.getFirst(), lines.getFirst());

        for (String line : lines) {
            assertTrue(line.contains("target_price_reached"), line);
            assertTrue(line.contains(PRODUCT_ID), line);
            assertTrue(line.contains("provider-a"), line);
            assertTrue(line.contains("7490.00 RUB"), line);
        }
    }

    @Test
    @DisplayName("Коды возврата: 0 при частичной деградации, 2 при некорректном вызове")
    void exitCodesFollowTheContract() throws IOException {
        Path configPath = writeConfig(
                List.of(new ProductConfig(PRODUCT_ID, 0)),
                provider("provider-a", "ok"),
                provider("provider-b", "500"),
                provider("provider-c", "ok"));

        CliRunner.Result partial = runCli(configPath, "--product", PRODUCT_ID);
        assertExitCode(0, partial);
        assertTrue(partial.stderr().contains("provider-b"), partial.toString());
        assertTrue(partial.stderr().contains("HTTP 500"), partial.toString());
        assertTrue(partial.stdout().contains("Провайдер: provider-c"), partial.toString());

        assertExitCode(2, runCli(configPath));
        assertExitCode(2, runCli(configPath, "--product", PRODUCT_ID, "--all"));
        assertExitCode(2, runCli(configPath, "--product", "unknown-product"));

        configPath = writeConfig(List.of(new ProductConfig(PRODUCT_ID, 0)), provider("provider-b", "500"));
        Path failedReportPath = tempDir.resolve("failed-report.json");

        assertExitCode(1, runCli(configPath, "--product", PRODUCT_ID, "--json-report", failedReportPath.toString()));

        JsonNode failedReport = readReport(failedReportPath);
        assertEquals("failed", failedReport.path("status").asText());

        JsonNode failedProduct = findProduct(failedReport, PRODUCT_ID);
        assertEquals("failed", failedProduct.path("status").asText());
        assertTrue(failedProduct.path("bestOffer").isNull());
        assertEquals(0, failedProduct.path("offers").size());
        assertEquals(1, failedProduct.path("providerErrors").size());

        Files.writeString(configPath, "{");
        assertExitCode(2, runCli(configPath, "--product", PRODUCT_ID));
    }

    private Path writeConfig(List<ProductConfig> products, ProviderConfig... providers) throws IOException {
        AppConfig config = new AppConfig(5000, 0, "RUB", List.of(providers), products);

        Path path = tempDir.resolve("config.json");
        objectMapper.writeValue(path.toFile(), config);
        return path;
    }

    private ProviderConfig provider(String providerId, String mode) {
        URI url = URI.create("http://127.0.0.1:%d/%s/offers?mode=%s"
                .formatted(server.getAddress().getPort(), providerId, mode));

        return new ProviderConfig(providerId, url);
    }

    private CliRunner.Result runCli(Path configPath, String... extraArguments) {
        List<String> arguments = new ArrayList<>(List.of(
                "--config", configPath.toString(),
                "--history-file", tempDir.resolve("history.jsonl").toString()));

        arguments.addAll(List.of(extraArguments));

        return CliRunner.run(tempDir, null, arguments.toArray(String[]::new));
    }

    private JsonNode readReport(Path path) throws IOException {
        JsonNode report = objectMapper.readTree(Files.readString(path));
        assertNotNull(report);
        assertTrue(report.isObject());
        return report;
    }

    private static JsonNode findProduct(JsonNode report, String productId) {
        for (JsonNode product : report.path("products")) {
            if (productId.equals(product.path("productId").asText())) {
                return product;
            }
        }

        throw new AssertionError("Product is missing from report: " + productId);
    }

    private static void assertSuccessfulProduct(JsonNode product) {
        assertEquals("success", product.path("status").asText());
        assertEquals(2, product.path("successfulProviderCount").intValue());

        JsonNode offers = product.path("offers");
        assertTrue(offers.isArray());
        assertEquals(2, offers.size());

        for (JsonNode offer : offers) {
            assertFalse(offer.path("providerId").asText().isBlank());
            assertFalse(offer.path("title").asText().isBlank());
            assertFalse(offer.path("url").asText().isBlank());
            assertTrue(offer.path("available").isBoolean());
            assertTrue(offer.path("deliveryDays").isIntegralNumber());
            assertTrue(offer.path("price").path("amountMinor").isIntegralNumber());
            assertEquals("RUB", offer.path("price").path("currency").asText());
        }

        assertTrue(product.path("bestOffer").isObject());
        assertTrue(product.path("bestOffer").path("available").asBoolean());

        JsonNode errors = product.path("providerErrors");
        assertTrue(errors.isArray());
        assertEquals(1, errors.size());
        assertEquals("provider-b", errors.get(0).path("providerId").asText());
        assertTrue(errors.get(0).path("message").asText().contains("HTTP 500"));
    }

    private static void assertExitCode(int expected, CliRunner.Result result) {
        assertEquals(expected, result.exitCode(), result.toString());
    }
}
