package academy.dealradar.provider;

import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.List;

/** Преобразует ответ провайдера A в общую модель предложения. */
public class ProviderAAdapter implements ProviderAdapter {

    private final ProviderJsonReader jsonReader;

    public ProviderAAdapter(ObjectMapper objectMapper) {
        this.jsonReader = new ProviderJsonReader(objectMapper);
    }

    @Override
    public List<Offer> adapt(String body, String productId, String providerId) throws IOException {
        if (body == null) {
            throw new IllegalArgumentException("Response body must not be null");
        }

        try {
            JsonNode root = jsonReader.readObject(body);

            if (root.isEmpty()) {
                return List.of();
            }

            Money price = new Money(jsonReader.readLong(root, "price"), jsonReader.readText(root, "currency"));

            Offer offer = new Offer(
                    productId,
                    providerId,
                    jsonReader.readText(root, "title"),
                    price,
                    URI.create(jsonReader.readText(root, "link")),
                    jsonReader.readBoolean(root, "inStock"),
                    jsonReader.readInt(root, "deliveryDays"));

            return List.of(offer);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IOException(
                    "Invalid response from provider '%s': %s".formatted(providerId, exception.getMessage()), exception);
        }
    }
}
