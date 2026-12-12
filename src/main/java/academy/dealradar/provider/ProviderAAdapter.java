package academy.dealradar.provider;

import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Преобразует ответ провайдера A в общую модель предложения. */
public class ProviderAAdapter {

    private final ObjectReader reader;

    public ProviderAAdapter(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("Object mapper must not be null");
        }

        this.reader = objectMapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public List<Offer> adapt(String body, String productId, String providerId) throws IOException {
        if (body == null) {
            throw new IllegalArgumentException("Response body must not be null");
        }

        try {
            @Nullable JsonNode root = reader.readValue(body);

            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("Response must be a JSON object");
            }

            if (root.isEmpty()) {
                return List.of();
            }

            Money price = new Money(readLong(root, "price"), readText(root, "currency"));

            Offer offer = new Offer(
                    productId,
                    providerId,
                    readText(root, "title"),
                    price,
                    URI.create(readText(root, "link")),
                    readBoolean(root, "inStock"),
                    readInt(root, "deliveryDays"));

            return List.of(offer);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IOException(
                    "Invalid response from provider '%s': %s".formatted(providerId, exception.getMessage()), exception);
        }
    }

    private static String readText(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isTextual()) {
            throw new IllegalArgumentException("Field '%s' must be a string".formatted(field));
        }

        return value.asText();
    }

    private static long readLong(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException("Field '%s' must be an integer within the long range".formatted(field));
        }

        return value.longValue();
    }

    private static int readInt(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("Field '%s' must be an integer within the int range".formatted(field));
        }

        return value.intValue();
    }

    private static boolean readBoolean(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isBoolean()) {
            throw new IllegalArgumentException("Field '%s' must be a boolean".formatted(field));
        }

        return value.booleanValue();
    }
}
