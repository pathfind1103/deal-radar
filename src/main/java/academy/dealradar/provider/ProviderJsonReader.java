package academy.dealradar.provider;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.jspecify.annotations.Nullable;

/** Читает JSON-ответ провайдера и проверяет типы обязательных полей. */
final class ProviderJsonReader {

    private final ObjectReader reader;

    ProviderJsonReader(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("Object mapper must not be null");
        }

        this.reader = objectMapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    JsonNode readObject(String body) throws JsonProcessingException {
        @Nullable JsonNode root = reader.readValue(body);

        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Response must be a JSON object");
        }

        return root;
    }

    JsonNode readObject(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isObject()) {
            throw new IllegalArgumentException("Field '%s' must be an object".formatted(field));
        }

        return value;
    }

    JsonNode readArray(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isArray()) {
            throw new IllegalArgumentException("Field '%s' must be an array".formatted(field));
        }

        return value;
    }

    String readText(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isTextual()) {
            throw new IllegalArgumentException("Field '%s' must be a string".formatted(field));
        }

        return value.asText();
    }

    long readLong(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException("Field '%s' must be an integer within the long range".formatted(field));
        }

        return value.longValue();
    }

    int readInt(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("Field '%s' must be an integer within the int range".formatted(field));
        }

        return value.intValue();
    }

    boolean readBoolean(JsonNode object, String field) {
        JsonNode value = object.required(field);

        if (!value.isBoolean()) {
            throw new IllegalArgumentException("Field '%s' must be a boolean".formatted(field));
        }

        return value.booleanValue();
    }
}
