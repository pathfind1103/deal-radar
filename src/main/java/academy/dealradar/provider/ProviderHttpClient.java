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

/** Выполняет HTTP-запросы с ограничением времени и числа повторов. */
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

        return fetchOffers(provider, productId, timeoutMs, retryCount, null);
    }

    public String fetchOffers(
            ProviderConfig provider,
            String productId,
            long timeoutMs,
            int retryCount,
            @Nullable ProviderTimeBudget budget)
            throws IOException {

        validateArguments(provider, productId, timeoutMs, retryCount);

        URI uri = buildRequestUri(provider.url(), productId);
        int retriesRemaining = retryCount;

        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IOException("Request to provider '%s' was interrupted".formatted(provider.id()));
            }

            HttpResponse<String> response = sendRequest(uri, provider.id(), timeoutMs, budget);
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

    private HttpResponse<String> sendRequest(
            URI uri, String providerId, long timeoutMs, @Nullable ProviderTimeBudget budget) throws IOException {

        long timeoutNanos =
                budget == null ? TimeUnit.MILLISECONDS.toNanos(timeoutMs) : budget.attemptTimeoutNanos(timeoutMs);

        if (timeoutNanos <= 0) {
            throw new HttpTimeoutException("Total HTTP time budget exhausted for provider '%s'".formatted(providerId));
        }

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofNanos(timeoutNanos))
                .header("Accept", "application/json")
                .GET()
                .build();

        long startedAt = System.nanoTime();

        try {
            return awaitResponse(request, providerId, timeoutNanos, startedAt);
        } finally {
            if (budget != null) {
                budget.consume(System.nanoTime() - startedAt);
            }
        }
    }

    private HttpResponse<String> awaitResponse(
            HttpRequest request, String providerId, long timeoutNanos, long startedAt) throws IOException {

        CompletableFuture<HttpResponse<String>> future =
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        try {
            long elapsedNanos = System.nanoTime() - startedAt;
            long waitNanos = Math.max(0L, timeoutNanos - elapsedNanos);

            return future.get(waitNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);

            throw new HttpTimeoutException("Request to provider '%s' timed out".formatted(providerId));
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
