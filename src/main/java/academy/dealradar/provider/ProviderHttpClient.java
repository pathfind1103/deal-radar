package academy.dealradar.provider;

import academy.dealradar.config.ProviderConfig;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** Выполняет HTTP-запросы к провайдерам и возвращает тело успешного ответа. */
public class ProviderHttpClient {
    private static final int HTTP_SUCCESS_MIN = 200;
    private static final int HTTP_SUCCESS_MAX = 299;

    private final HttpClient httpClient;

    public ProviderHttpClient(HttpClient httpClient) {
        if (httpClient == null) {
            throw new IllegalArgumentException("HTTP client must not be null");
        }

        this.httpClient = httpClient;
    }

    public String fetchOffers(ProviderConfig provider, String productId, long timeoutMs) throws IOException {
        if (provider == null) {
            throw new IllegalArgumentException("Provider must not be null");
        }

        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs must be greater than zero");
        }

        URI uri = buildRequestUri(provider.url(), productId);

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Accept", "application/json")
                .GET()
                .build();

        HttpResponse<String> response;

        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Request to provider '%s' was interrupted".formatted(provider.id()), exception);
        } catch (IOException exception) {
            throw new IOException(
                    "Request to provider '%s' failed: %s".formatted(provider.id(), exception.getMessage()), exception);
        }

        int status = response.statusCode();

        if (status < HTTP_SUCCESS_MIN || status > HTTP_SUCCESS_MAX) {
            throw new IOException("Provider '%s' returned HTTP %d".formatted(provider.id(), status));
        }

        return response.body();
    }

    private static URI buildRequestUri(URI baseUri, String productId) {
        String productQuery = "product=" + URLEncoder.encode(productId, StandardCharsets.UTF_8);
        @Nullable String existingQuery = baseUri.getRawQuery();

        String query =
                existingQuery == null || existingQuery.isEmpty() ? productQuery : existingQuery + "&" + productQuery;

        return URI.create(
                "%s://%s%s?%s".formatted(baseUri.getScheme(), baseUri.getRawAuthority(), baseUri.getRawPath(), query));
    }
}
