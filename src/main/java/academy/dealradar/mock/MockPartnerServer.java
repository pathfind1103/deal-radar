package academy.dealradar.mock;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;

/**
 * Mock-сервер трёх партнёрских API. Дан готовым, писать его не нужно.
 *
 * <p>Запуск: {@code ./gradlew runMockServer} — поднимется на {@code http://localhost:8085}.
 *
 * <pre>
 * GET /provider-a/offers?product=headphones-x
 * GET /provider-b/offers?product=headphones-x
 * GET /provider-c/offers?product=headphones-x
 * </pre>
 *
 * <p>Параметр {@code mode} включает сбой:
 *
 * <pre>
 * ?mode=empty         пустой список предложений
 * ?mode=invalid-json  битый JSON
 * ?mode=429           Too Many Requests
 * ?mode=500           Internal Server Error
 * ?mode=slow          ответ через 5 секунд
 * </pre>
 */
public final class MockPartnerServer {

    public static final int DEFAULT_PORT = 8085;

    private static final int HTTP_OK = 200;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_SERVER_ERROR = 500;
    private static final long SLOW_RESPONSE_MILLIS = 5_000L;
    private static final int THREAD_POOL_SIZE = 4;
    private static final int SHUTDOWN_DELAY_SECONDS = 0;

    private MockPartnerServer() {}

    public static void main(String[] args) throws IOException {
        var port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        var server = start(port);

        System.out.println("Mock-сервер партнёров слушает http://localhost:" + port);
        System.out.println("Справка и список товаров: http://localhost:" + port + "/");
        System.out.println("Остановить: Ctrl+C");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(SHUTDOWN_DELAY_SECONDS)));
    }

    /**
     * Запускает сервер и сразу возвращает управление.
     *
     * @param port номер порта; {@code 0} — система выдаст свободный, его вернёт {@code server.getAddress().getPort()}
     */
    public static HttpServer start(int port) throws IOException {
        var server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", MockPartnerServer::handleIndex);
        server.createContext("/provider-a/offers", exchange -> handleOffers(exchange, "a"));
        server.createContext("/provider-b/offers", exchange -> handleOffers(exchange, "b"));
        server.createContext("/provider-c/offers", exchange -> handleOffers(exchange, "c"));
        server.setExecutor(Executors.newFixedThreadPool(THREAD_POOL_SIZE));
        server.start();
        return server;
    }

    private static void handleOffers(HttpExchange exchange, String provider) throws IOException {
        var query = parseQuery(exchange.getRequestURI().getRawQuery());
        var product = query.getOrDefault("product", "");
        var mode = query.getOrDefault("mode", "ok");

        switch (mode) {
            case "429" -> {
                respond(exchange, HTTP_TOO_MANY_REQUESTS, "{\"error\":\"too many requests\"}");
                return;
            }
            case "500" -> {
                respond(exchange, HTTP_SERVER_ERROR, "{\"error\":\"internal error\"}");
                return;
            }
            case "invalid-json" -> {
                respond(exchange, HTTP_OK, "{\"price\": 749000, \"currency\": ");
                return;
            }
            case "slow" -> sleep();
            default -> {}
        }

        var empty = "empty".equals(mode);
        var entry = empty ? null : Catalog.find(product, provider);
        if (entry == null && !empty) {
            respond(exchange, HTTP_NOT_FOUND, "{\"error\":\"unknown product\"}");
            return;
        }

        respond(exchange, HTTP_OK, render(provider, product, entry));
    }

    private static String render(String provider, String product, Catalog.@Nullable Entry entry) {
        return switch (provider) {
            case "a" -> renderProviderA(product, entry);
            case "b" -> renderProviderB(product, entry);
            case "c" -> renderProviderC(product, entry);
            default -> "{}";
        };
    }

    /** Формат A: плоский объект, цена в поле price. */
    private static String renderProviderA(String product, Catalog.@Nullable Entry entry) {
        if (entry == null) {
            return "{}";
        }
        var template = "{\"title\":\"%s\",\"price\":%d,\"currency\":\"RUB\","
                + "\"deliveryDays\":%d,\"inStock\":%b,\"link\":\"https://partner-a.example/%s\"}";
        return template.formatted(
                Catalog.title(product, "a"), entry.priceMinor(), entry.deliveryDays(), entry.available(), product);
    }

    /** Формат B: массив items, цена во вложенном объекте cost. */
    private static String renderProviderB(String product, Catalog.@Nullable Entry entry) {
        if (entry == null) {
            return "{\"items\":[]}";
        }
        var template = "{\"items\":[{\"name\":\"%s\",\"cost\":{\"amount\":%d,\"currencyCode\":\"RUB\"},"
                + "\"shipping\":{\"days\":%d},\"available\":%b,\"url\":\"https://partner-b.example/%s\"}]}";
        return template.formatted(
                Catalog.title(product, "b"), entry.priceMinor(), entry.deliveryDays(), entry.available(), product);
    }

    /** Формат C: массив offers, snake_case, цена сразу в копейках. */
    private static String renderProviderC(String product, Catalog.@Nullable Entry entry) {
        if (entry == null) {
            return "{\"offers\":[]}";
        }
        var template = "{\"offers\":[{\"caption\":\"%s\",\"price_rub_minor\":%d,\"in_stock\":%b,"
                + "\"delivery_days\":%d,\"deeplink\":\"https://partner-c.example/%s\"}]}";
        return template.formatted(
                Catalog.title(product, "c"), entry.priceMinor(), entry.available(), entry.deliveryDays(), product);
    }

    private static void handleIndex(HttpExchange exchange) throws IOException {
        var help = """
                Mock-сервер партнёрских API

                Эндпоинты:
                  GET /provider-a/offers?product=<id>
                  GET /provider-b/offers?product=<id>
                  GET /provider-c/offers?product=<id>

                Режимы сбоев (параметр mode):
                  ?mode=empty         пустой список предложений
                  ?mode=invalid-json  битый JSON
                  ?mode=429           Too Many Requests
                  ?mode=500           Internal Server Error
                  ?mode=slow          ответ через 5 секунд

                Пример:
                  /provider-b/offers?product=headphones-x&mode=500

                Товары: """ + String.join(", ", Catalog.PRODUCTS) + "\n";
        respondText(exchange, HTTP_OK, help);
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return Map.of();
        }
        var result = new HashMap<String, String>();
        for (var pair : rawQuery.split("&")) {
            var separator = pair.indexOf('=');
            if (separator > 0) {
                result.put(pair.substring(0, separator), pair.substring(separator + 1));
            }
        }
        return result;
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        write(exchange, status, json);
    }

    private static void respondText(HttpExchange exchange, int status, String text) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
        write(exchange, status, text);
    }

    private static void write(HttpExchange exchange, int status, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(SLOW_RESPONSE_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
