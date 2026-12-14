package academy.dealradar.provider;

import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Преобразует ответ провайдера B в общий список предложений. */
public class ProviderBAdapter implements ProviderAdapter {

    private final ProviderJsonReader jsonReader;

    public ProviderBAdapter(ObjectMapper objectMapper) {
        this.jsonReader = new ProviderJsonReader(objectMapper);
    }

    @Override
    public List<Offer> adapt(String body, String productId, String providerId) throws IOException {
        if (body == null) {
            throw new IllegalArgumentException("Response body must not be null");
        }

        try {
            JsonNode root = jsonReader.readObject(body);
            JsonNode items = jsonReader.readArray(root, "items");

            List<Offer> offers = new ArrayList<>(items.size());

            for (JsonNode item : items) {
                JsonNode cost = jsonReader.readObject(item, "cost");
                JsonNode shipping = jsonReader.readObject(item, "shipping");

                Money price = new Money(jsonReader.readLong(cost, "amount"), jsonReader.readText(cost, "currencyCode"));

                Offer offer = new Offer(
                        productId,
                        providerId,
                        jsonReader.readText(item, "name"),
                        price,
                        URI.create(jsonReader.readText(item, "url")),
                        jsonReader.readBoolean(item, "available"),
                        jsonReader.readInt(shipping, "days"));

                offers.add(offer);
            }

            return List.copyOf(offers);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IOException(
                    "Invalid response from provider '%s': %s".formatted(providerId, exception.getMessage()), exception);
        }
    }
}
