package academy.dealradar.config;

import academy.dealradar.exception.UserInputException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** Читает JSON-конфиг и сообщает об ошибках его содержимого или пути. */
public class JsonConfigLoader {

    private final ObjectReader reader;

    public JsonConfigLoader(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("Object mapper must not be null");
        }

        ObjectMapper configuredMapper = objectMapper.copy();

        configuredMapper
                .coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);

        configuredMapper
                .coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);

        this.reader = configuredMapper
                .readerFor(AppConfig.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }

    public AppConfig load(Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Config path must not be null");
        }

        Path source = path.toAbsolutePath().normalize();

        if (!Files.isRegularFile(source)) {
            throw new UserInputException("Config path must point to an existing regular file: %s".formatted(source));
        }

        try (InputStream input = Files.newInputStream(source)) {
            @Nullable AppConfig config = reader.readValue(input);

            if (config == null) {
                throw new UserInputException("Config must be a JSON object: %s".formatted(source));
            }

            return config;
        } catch (JsonProcessingException exception) {
            throw new UserInputException(
                    "Invalid JSON config '%s': %s".formatted(source, describeError(exception)), exception);
        } catch (NoSuchFileException | NotDirectoryException | AccessDeniedException exception) {
            throw new UserInputException("Cannot read config file: %s".formatted(source), exception);
        } catch (IOException exception) {
            throw new IOException("Failed to read config file: %s".formatted(source), exception);
        }
    }

    private String describeError(JsonProcessingException exception) {
        if (!(exception instanceof JsonMappingException mappingException)) {
            return exception.getOriginalMessage();
        }

        StringBuilder fieldPath = new StringBuilder();

        for (JsonMappingException.Reference reference : mappingException.getPath()) {
            @Nullable String fieldName = reference.getFieldName();

            if (fieldName != null) {
                if (!fieldPath.isEmpty()) {
                    fieldPath.append('.');
                }

                fieldPath.append(fieldName);
            } else if (reference.getIndex() >= 0) {
                fieldPath.append('[').append(reference.getIndex()).append(']');
            }
        }

        if (fieldPath.isEmpty()) {
            return exception.getOriginalMessage();
        }

        return "Field '%s': %s".formatted(fieldPath, exception.getOriginalMessage());
    }
}
