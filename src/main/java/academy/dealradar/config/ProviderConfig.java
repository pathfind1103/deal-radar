package academy.dealradar.config;

import java.net.URI;

/** Идентификатор провайдера и адрес его API. */
public record ProviderConfig(String id, URI url) {
    public ProviderConfig {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Provider ID must not be null or blank");
        }

        if (url == null) {
            throw new IllegalArgumentException("Provider URL must not be null");
        }

        boolean http = "http".equalsIgnoreCase(url.getScheme());
        boolean https = "https".equalsIgnoreCase(url.getScheme());

        if ((!http && !https) || url.getHost() == null) {
            throw new IllegalArgumentException("Provider URL must be an absolute HTTP or HTTPS address");
        }
    }
}
