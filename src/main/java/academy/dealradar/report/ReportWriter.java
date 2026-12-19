package academy.dealradar.report;

import academy.dealradar.exception.UserInputException;
import academy.dealradar.model.Alert;
import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import academy.dealradar.model.ProductCheckResult;
import academy.dealradar.model.ProviderError;
import academy.dealradar.model.RunReport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.jspecify.annotations.Nullable;

/** Сохраняет результат запуска в JSON и Markdown. */
public class ReportWriter {

    private final ObjectMapper objectMapper;
    private final ObjectWriter jsonWriter;

    public ReportWriter(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("Object mapper must not be null");
        }

        this.objectMapper = objectMapper.copy();
        this.jsonWriter = this.objectMapper.writerWithDefaultPrettyPrinter();
    }

    public void writeJson(RunReport report, Path outputPath) throws IOException {
        validateReport(report);

        String content = jsonWriter.writeValueAsString(toJson(report)) + "\n";
        writeFile(outputPath, content);
    }

    public void writeMarkdown(RunReport report, Path outputPath) throws IOException {
        validateReport(report);

        writeFile(outputPath, toMarkdown(report));
    }

    private ObjectNode toJson(RunReport report) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("generatedAt", report.generatedAt().toString());
        root.put("status", report.status());

        ArrayNode products = root.putArray("products");

        for (ProductCheckResult product : report.products()) {
            products.add(toProductJson(product));
        }

        ArrayNode alerts = root.putArray("alerts");

        for (Alert alert : report.alerts()) {
            ObjectNode node = objectMapper.valueToTree(alert);
            node.put("type", alert.type().code());
            alerts.add(node);
        }

        return root;
    }

    private ObjectNode toProductJson(ProductCheckResult product) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("productId", product.productId());
        node.put("status", product.isSuccessful() ? "success" : "failed");
        node.put("successfulProviderCount", product.successfulProviderCount());
        node.set("offers", objectMapper.valueToTree(product.offers()));
        node.set("providerErrors", objectMapper.valueToTree(product.providerErrors()));

        @Nullable Offer bestOffer = product.bestOffer().orElse(null);

        if (bestOffer == null) {
            node.putNull("bestOffer");
        } else {
            node.set("bestOffer", objectMapper.valueToTree(bestOffer));
        }

        return node;
    }

    private static String toMarkdown(RunReport report) {
        StringBuilder text = new StringBuilder("# Deal Radar\n\n");
        text.append("Время запуска: ").append(report.generatedAt()).append("\n\n");
        text.append("Статус: ").append(report.status()).append("\n\n");

        for (ProductCheckResult product : report.products()) {
            appendProduct(text, product);
        }

        appendAlerts(text, report);

        return text.toString();
    }

    private static void appendProduct(StringBuilder text, ProductCheckResult product) {
        text.append("## Товар: ").append(escapeMarkdown(product.productId())).append("\n\n");

        text.append("Статус: ")
                .append(product.isSuccessful() ? "success" : "failed")
                .append("; успешных провайдеров: ")
                .append(product.successfulProviderCount())
                .append("\n\n");

        text.append("### Все предложения\n\n");

        if (product.offers().isEmpty()) {
            text.append("Предложений нет.\n");
        } else {
            for (Offer offer : product.offers()) {
                appendOffer(text, offer);
            }
        }

        text.append("\n### Лучшее предложение\n\n");
        @Nullable Offer bestOffer = product.bestOffer().orElse(null);

        if (bestOffer == null) {
            text.append("Подходящих предложений нет.\n");
        } else {
            appendOffer(text, bestOffer);
        }

        text.append("\n### Ошибки провайдеров\n\n");

        if (product.providerErrors().isEmpty()) {
            text.append("Нет.\n");
        } else {
            for (ProviderError error : product.providerErrors()) {
                text.append("- ")
                        .append(escapeMarkdown(error.providerId()))
                        .append(": ")
                        .append(escapeMarkdown(error.message()))
                        .append('\n');
            }
        }

        text.append('\n');
    }

    private static void appendOffer(StringBuilder text, Offer offer) {
        text.append("- ")
                .append(escapeMarkdown(offer.providerId()))
                .append(": ")
                .append(escapeMarkdown(offer.title()))
                .append("; цена: ")
                .append(escapeMarkdown(formatMoney(offer.price())))
                .append("; доступен: ")
                .append(offer.available() ? "да" : "нет")
                .append("; доставка: ")
                .append(offer.deliveryDays())
                .append(" дн.; ссылка: ")
                .append(escapeMarkdown(offer.url().toString()))
                .append('\n');
    }

    private static void appendAlerts(StringBuilder text, RunReport report) {
        text.append("## Алерты\n\n");

        if (report.alerts().isEmpty()) {
            text.append("Нет.\n");
            return;
        }

        for (Alert alert : report.alerts()) {
            text.append("- `")
                    .append(alert.type().code())
                    .append("`: товар ")
                    .append(escapeMarkdown(alert.productId()))
                    .append("; провайдер ")
                    .append(escapeMarkdown(alert.providerId()))
                    .append("; цена ")
                    .append(escapeMarkdown(formatMoney(alert.price())));

            @Nullable Money previousPrice = alert.previousPrice();

            if (previousPrice != null) {
                text.append("; предыдущая цена ").append(escapeMarkdown(formatMoney(previousPrice)));
            }

            text.append('\n');
        }
    }

    private static String formatMoney(Money money) {
        return BigDecimal.valueOf(money.amountMinor(), 2).toPlainString() + " " + money.currency();
    }

    private static String escapeMarkdown(String value) {
        return value.replace("\\", "\\\\")
                .replace("`", "\\`")
                .replace("*", "\\*")
                .replace("_", "\\_")
                .replace("[", "\\[")
                .replace("]", "\\]")
                .replace("|", "\\|")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    private static void writeFile(Path outputPath, String content) throws IOException {
        if (outputPath == null) {
            throw new IllegalArgumentException("Report path must not be null");
        }

        Path target = outputPath.toAbsolutePath().normalize();
        @Nullable Path directory = target.getParent();

        if (directory == null || Files.isDirectory(target)) {
            throw new UserInputException("Report path must point to a file: %s".formatted(target));
        }

        @Nullable Path temporary = null;

        try {
            Files.createDirectories(directory);
            temporary = Files.createTempFile(directory, ".deal-radar-report-", ".tmp");
            Files.writeString(temporary, content, StandardCharsets.UTF_8);

            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            if (temporary != null) {
                deleteTemporary(temporary, exception);
            }

            throw new IOException("Cannot write report '%s': %s".formatted(target, exception.getMessage()), exception);
        }
    }

    private static void deleteTemporary(Path temporary, IOException originalException) {
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException cleanupException) {
            originalException.addSuppressed(cleanupException);
        }
    }

    private static void validateReport(RunReport report) {
        if (report == null) {
            throw new IllegalArgumentException("Run report must not be null");
        }
    }
}
