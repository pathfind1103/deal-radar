package academy.dealradar.provider;

import academy.dealradar.config.ProviderConfig;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

/** Выполняет HTTP-запросы к провайдерам с ограниченным числом повторов. */
public class ProviderHttpClient {

    private static final int HTTP_SUCCESS_MIN = 200;
    private static final int HTTP_SUCCESS_MAX = 299;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_SERVER_ERROR_MIN = 500;
    private static final int HTTP_SERVER_ERROR_MAX = 599;

    private final HttpClient httpClient;

    public ProviderHttpClient(HttpClient httpClient) {
        if (httpClient == null) {
            throw new IllegalArgumentException("HTTP client must not be null");
        }

        this.httpClient = httpClient;
    }

    public String fetchOffers(ProviderConfig provider, String productId, long timeoutMs, int retryCount)
            throws IOException {

        validateArguments(provider, productId, timeoutMs, retryCount);

        URI uri = buildRequestUri(provider.url(), productId);

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Accept", "application/json")
                .GET()
                .build();

        int retriesRemaining = retryCount;

        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("Request to provider '%s' was interrupted".formatted(provider.id()));
            }

            HttpResponse<String> response = sendRequest(request, provider.id(), timeoutMs);
            int status = response.statusCode();

            if (status >= HTTP_SUCCESS_MIN && status <= HTTP_SUCCESS_MAX) {
                return response.body();
            }

            if (!isRetryableStatus(status) || retriesRemaining == 0) {
                throw new IOException("Provider '%s' returned HTTP %d".formatted(provider.id(), status));
            }

            retriesRemaining--;
        }
    }

    private static void validateArguments(ProviderConfig provider, String productId, long timeoutMs, int retryCount) {

        if (provider == null) {
            throw new IllegalArgumentException("Provider must not be null");
        }

        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Product ID must not be null or blank");
        }

        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("timeoutMs must be greater than zero");
        }

        if (retryCount < 0) {
            throw new IllegalArgumentException("retryCount must not be negative");
        }
    }

    private HttpResponse<String> sendRequest(HttpRequest request, String providerId, long timeoutMs)
            throws IOException {

        CompletableFuture<HttpResponse<String>> future =
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);

            throw new HttpTimeoutException(
                    "Request to provider '%s' timed out after %d ms".formatted(providerId, timeoutMs));
        } catch (InterruptedException exception) {
            future.cancel(true);
            Thread.currentThread().interrupt();

            throw new IOException("Request to provider '%s' was interrupted".formatted(providerId), exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();

            if (cause instanceof IOException ioException) {
                throw new IOException(
                        "Request to provider '%s' failed: %s".formatted(providerId, ioException.getMessage()),
                        ioException);
            }

            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }

            if (cause instanceof Error error) {
                throw error;
            }

            throw new IllegalStateException("Unexpected HTTP failure for provider '%s'".formatted(providerId), cause);
        }
    }

    private static boolean isRetryableStatus(int status) {
        return status == HTTP_TOO_MANY_REQUESTS || (status >= HTTP_SERVER_ERROR_MIN && status <= HTTP_SERVER_ERROR_MAX);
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
