package academy.dealradar.history;

import academy.dealradar.model.Money;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Хранит историю цен в JSONL и возвращает последние цены нужной валюты. */
public class PriceHistoryStore {

    private final ObjectReader reader;
    private final ObjectWriter writer;

    public PriceHistoryStore(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("Object mapper must not be null");
        }

        ObjectMapper historyMapper = objectMapper.copy().registerModule(new JavaTimeModule());

        historyMapper
                .coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);

        historyMapper
                .coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);

        this.reader = historyMapper
                .readerFor(PriceHistoryEntry.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT);

        this.writer = historyMapper
                .writerFor(PriceHistoryEntry.class)
                .without(SerializationFeature.INDENT_OUTPUT)
                .without(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public Map<String, Money> readLatestPrices(Path path, String currency) throws IOException {
        Path source = normalizePath(path);

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency must not be null or blank");
        }

        String normalizedCurrency = currency.strip().toUpperCase(Locale.ROOT);
        Map<String, Money> prices = new HashMap<>();

        try (BufferedReader input = Files.newBufferedReader(source, StandardCharsets.UTF_8)) {
            @Nullable String line;
            long lineNumber = 0;

            while ((line = input.readLine()) != null) {
                lineNumber++;

                if (line.isBlank()) {
                    continue;
                }

                PriceHistoryEntry entry = readEntry(line, lineNumber);

                if (entry.price().currency().equals(normalizedCurrency)) {
                    prices.put(entry.productId(), entry.price());
                }
            }
        } catch (NoSuchFileException exception) {
            return Map.of();
        } catch (IOException exception) {
            throw new IOException(
                    "Cannot read price history '%s': %s".formatted(source, exception.getMessage()), exception);
        }

        return Map.copyOf(prices);
    }

    public void append(Path path, List<PriceHistoryEntry> entries) throws IOException {
        Path target = normalizePath(path);

        if (entries == null) {
            throw new IllegalArgumentException("History entries must not be null");
        }

        List<PriceHistoryEntry> batch = List.copyOf(entries);

        if (batch.isEmpty()) {
            return;
        }

        try {
            StringBuilder content = new StringBuilder();

            for (PriceHistoryEntry entry : batch) {
                content.append(writer.writeValueAsString(entry)).append('\n');
            }

            @Nullable Path directory = target.getParent();

            if (directory != null) {
                Files.createDirectories(directory);
            }

            if (needsLineSeparator(target)) {
                content.insert(0, '\n');
            }

            Files.writeString(
                    target,
                    content.toString(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException exception) {
            throw new IOException(
                    "Cannot append price history '%s': %s".formatted(target, exception.getMessage()), exception);
        }
    }

    private PriceHistoryEntry readEntry(String json, long lineNumber) throws IOException {
        try {
            @Nullable PriceHistoryEntry entry = reader.readValue(json);

            if (entry == null) {
                throw new IOException("History entry at line %d must be a JSON object".formatted(lineNumber));
            }

            return entry;
        } catch (JsonProcessingException exception) {
            throw new IOException(
                    "Invalid history entry at line %d: %s".formatted(lineNumber, exception.getOriginalMessage()),
                    exception);
        }
    }

    private static boolean needsLineSeparator(Path path) throws IOException {
        try (FileChannel input = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = input.size();

            if (size == 0) {
                return false;
            }

            ByteBuffer lastByte = ByteBuffer.allocate(1);

            if (input.read(lastByte, size - 1) != 1) {
                throw new IOException("Cannot read the last byte of price history");
            }

            return lastByte.get(0) != '\n';
        } catch (NoSuchFileException exception) {
            return false;
        }
    }

    private static Path normalizePath(Path path) {
        if (path == null) {
            throw new IllegalArgumentException("History path must not be null");
        }

        return path.toAbsolutePath().normalize();
    }
}
