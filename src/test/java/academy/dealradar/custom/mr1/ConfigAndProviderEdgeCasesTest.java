package academy.dealradar.custom.mr1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.exception.UserInputException;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.support.CliRunner;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Собственные проверки конфига и провайдера")
class ConfigAndProviderEdgeCasesTest {

    private static final String PRODUCT_ID = "headphones-x";
    private static final String PROVIDER_ID = "provider-a";

    private static final String VALID_RESPONSE = """
            {
              "title": "Наушники X",
              "price": 749000,
              "currency": "RUB",
              "deliveryDays": 2,
              "inStock": true,
              "link": "https://partner-a.example/headphones-x"
            }
            """;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ProviderAAdapter adapter = new ProviderAAdapter(objectMapper);

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @ValueSource(strings = {"{", "null", "[]", "{}"})
    @DisplayName("Некорректный JSON-конфиг отклоняется")
    void invalidConfigIsRejected(String json) throws IOException {
        Path configPath = tempDir.resolve("config.json");
        Files.writeString(configPath, json);

        JsonConfigLoader loader = new JsonConfigLoader(objectMapper);

        UserInputException exception = assertThrows(UserInputException.class, () -> loader.load(configPath));

        assertTrue(exception.getMessage().contains("config.json"), exception.getMessage());
    }

    @Test
    @DisplayName("Ответ без цены отклоняется с указанием поля и провайдера")
    void missingPriceIsRejected() throws IOException {
        ObjectNode response = (ObjectNode) objectMapper.readTree(VALID_RESPONSE);
        response.remove("price");

        IOException exception =
                assertThrows(IOException.class, () -> adapter.adapt(response.toString(), PRODUCT_ID, PROVIDER_ID));

        assertTrue(exception.getMessage().contains("price"), exception.getMessage());
        assertTrue(exception.getMessage().contains(PROVIDER_ID), exception.getMessage());
    }

    @Test
    @DisplayName("Пустой объект означает отсутствие предложений")
    void emptyResponseProducesNoOffers() throws IOException {
        var offers = adapter.adapt("{}", PRODUCT_ID, PROVIDER_ID);

        assertTrue(offers.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 9_007_199_254_740_993L, Long.MAX_VALUE})
    @DisplayName("Допустимые цены сохраняются без потери точности")
    void boundaryPricesArePreserved(long amountMinor) throws IOException {
        ObjectNode response = (ObjectNode) objectMapper.readTree(VALID_RESPONSE);
        response.put("price", amountMinor);

        var offers = adapter.adapt(response.toString(), PRODUCT_ID, PROVIDER_ID);

        assertEquals(1, offers.size());
        assertEquals(amountMinor, offers.getFirst().price().amountMinor());
        assertEquals("RUB", offers.getFirst().price().currency());
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 500})
    @DisplayName("HTTP-ошибка единственного провайдера приводит к коду 1")
    @Timeout(15)
    void httpErrorIsReportedByCli(int status) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);

        server.createContext("/offers", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(status, -1);
            }
        });

        server.start();

        try {
            Path configPath = writeConfig(server.getAddress().getPort());

            CliRunner.Result result = CliRunner.run(
                    "--config", configPath.toString(),
                    "--product", PRODUCT_ID,
                    "--history-file", tempDir.resolve("history.jsonl").toString());

            assertEquals(1, result.exitCode(), result.toString());
            assertTrue(result.stderr().contains("HTTP " + status), result.toString());
            assertTrue(result.stderr().contains(PROVIDER_ID), result.toString());
        } finally {
            server.stop(0);
        }
    }

    private Path writeConfig(int port) throws IOException {
        Path configPath = tempDir.resolve("config.json");

        Files.writeString(configPath, """
                {
                  "timeoutMs": 2000,
                  "retryCount": 0,
                  "currency": "RUB",
                  "providers": [
                    {
                      "id": "provider-a",
                      "url": "http://localhost:%d/offers"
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

        return configPath;
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"749000\"", "749000.5", "9223372036854775808"})
    @DisplayName("Цена неверного типа или вне диапазона отклоняется")
    void invalidPriceIsRejected(String priceJson) throws IOException {
        ObjectNode response = (ObjectNode) objectMapper.readTree(VALID_RESPONSE);
        response.set("price", objectMapper.readTree(priceJson));

        IOException exception =
                assertThrows(IOException.class, () -> adapter.adapt(response.toString(), PRODUCT_ID, PROVIDER_ID));

        assertTrue(exception.getMessage().contains("price"), exception.getMessage());
    }
}
