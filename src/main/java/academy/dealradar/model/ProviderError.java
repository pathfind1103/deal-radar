package academy.dealradar.model;

/** Сведения об ошибке конкретного провайдера. */
public record ProviderError(String providerId, String message) {

    public ProviderError {
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("Provider ID must not be null or blank");
        }

        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Provider error message must not be null or blank");
        }
    }
}
