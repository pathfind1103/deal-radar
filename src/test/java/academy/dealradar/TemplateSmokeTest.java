package academy.dealradar;

import static org.assertj.core.api.Assertions.assertThat;

import academy.dealradar.mock.MockPartnerServer;
import academy.dealradar.support.CliRunner;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Проверка окружения. Если эти тесты упали — дело в настройке, а не в задании, см. README.
 *
 * <p>Заодно показывают, как поднять mock-сервер прямо в тесте: порт {@code 0} означает «любой свободный».
 */
@DisplayName("Проверка окружения")
class TemplateSmokeTest {

    private static final Path EXAMPLE_CONFIG = Path.of("config", "config.example.json");

    private static HttpServer server;
    private static String baseUrl;

    @BeforeAll
    static void startMockServer() throws IOException {
        server = MockPartnerServer.start(0);
        baseUrl = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopMockServer() {
        server.stop(0);
    }

    @Test
    @DisplayName("Приложение запускается и завершается с кодом 0")
    void applicationStartsAndExitsCleanly() {
        var result = CliRunner.run("--help");

        assertThat(result.exitCode())
                .as("Программа завершилась с ненулевым кодом.%n%s", result)
                .isZero();

        assertThat(result.stdout()).as("Программа ничего не напечатала").isNotBlank();
    }

    @Test
    @DisplayName("Пример конфига — валидный JSON")
    void exampleConfigIsValidJson() {
        assertThat(EXAMPLE_CONFIG).exists();
        try {
            var tree = new ObjectMapper().readTree(Files.readString(EXAMPLE_CONFIG));
            assertThat(tree.get("providers")).hasSize(3);
            assertThat(tree.get("products")).isNotEmpty();
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось прочитать " + EXAMPLE_CONFIG, e);
        }
    }

    @Test
    @DisplayName("Три провайдера отвечают тремя разными форматами")
    void providersUseDifferentFormats() {
        var a = get("/provider-a/offers?product=headphones-x");
        var b = get("/provider-b/offers?product=headphones-x");
        var c = get("/provider-c/offers?product=headphones-x");

        assertThat(a.body()).contains("\"price\":749000").contains("\"deliveryDays\":2");
        assertThat(b.body()).contains("\"cost\":{\"amount\":739000").contains("\"shipping\":{\"days\":5}");
        assertThat(c.body()).contains("\"price_rub_minor\":739000").contains("\"delivery_days\":3");
    }

    @Test
    @DisplayName("Режимы сбоев mock-сервера работают")
    void faultModesWork() {
        assertThat(get("/provider-a/offers?product=headphones-x&mode=429").statusCode())
                .isEqualTo(429);
        assertThat(get("/provider-a/offers?product=headphones-x&mode=500").statusCode())
                .isEqualTo(500);
        assertThat(get("/provider-b/offers?product=headphones-x&mode=empty").body())
                .isEqualTo("{\"items\":[]}");

        var invalid = get("/provider-a/offers?product=headphones-x&mode=invalid-json");
        assertThat(invalid.statusCode()).isEqualTo(200);
        assertThat(invalid.body()).doesNotEndWith("}");
    }

    private static HttpResponse<String> get(String path) {
        try (var client =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(10))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException("Запрос к mock-серверу не удался: " + path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Запрос прерван", e);
        }
    }
}
