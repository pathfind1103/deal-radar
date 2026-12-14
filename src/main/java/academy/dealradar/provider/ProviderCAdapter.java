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

/** Преобразует ответ провайдера C в общий список предложений. */
public class ProviderCAdapter implements ProviderAdapter {

    private final ProviderJsonReader jsonReader;

    public ProviderCAdapter(ObjectMapper objectMapper) {
        this.jsonReader = new ProviderJsonReader(objectMapper);
    }

    @Override
    public List<Offer> adapt(String body, String productId, String providerId) throws IOException {
        if (body == null) {
            throw new IllegalArgumentException("Response body must not be null");
        }

        try {
            JsonNode root = jsonReader.readObject(body);
            JsonNode sourceOffers = jsonReader.readArray(root, "offers");

            List<Offer> offers = new ArrayList<>(sourceOffers.size());

            for (JsonNode item : sourceOffers) {
                Money price = new Money(jsonReader.readLong(item, "price_rub_minor"), "RUB");

                Offer offer = new Offer(
                        productId,
                        providerId,
                        jsonReader.readText(item, "caption"),
                        price,
                        URI.create(jsonReader.readText(item, "deeplink")),
                        jsonReader.readBoolean(item, "in_stock"),
                        jsonReader.readInt(item, "delivery_days"));

                offers.add(offer);
            }

            return List.copyOf(offers);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IOException(
                    "Invalid response from provider '%s': %s".formatted(providerId, exception.getMessage()), exception);
        }
    }
}
