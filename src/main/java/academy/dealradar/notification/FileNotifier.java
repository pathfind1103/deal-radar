package academy.dealradar.notification;

import academy.dealradar.exception.UserInputException;
import academy.dealradar.model.Alert;
import academy.dealradar.model.Money;
import academy.dealradar.model.RunReport;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** Дописывает алерты запуска в текстовый файл уведомлений. */
public class FileNotifier {

    public void notifyAlerts(RunReport report, Path outputPath) throws IOException {
        if (report == null) {
            throw new IllegalArgumentException("Run report must not be null");
        }

        if (outputPath == null) {
            throw new IllegalArgumentException("Notification path must not be null");
        }

        if (report.alerts().isEmpty()) {
            return;
        }

        Path target = outputPath.toAbsolutePath().normalize();
        @Nullable Path directory = target.getParent();

        if (directory == null || Files.isDirectory(target)) {
            throw new UserInputException("Notification path must point to a file: %s".formatted(target));
        }

        StringBuilder content = new StringBuilder();

        for (Alert alert : report.alerts()) {
            content.append(formatAlert(report.generatedAt(), alert)).append('\n');
        }

        try {
            Files.createDirectories(directory);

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
                    "Cannot append notifications '%s': %s".formatted(target, exception.getMessage()), exception);
        }
    }

    private static String formatAlert(Instant generatedAt, Alert alert) {
        String line = "%s %s product=%s provider=%s price=%s"
                .formatted(
                        generatedAt,
                        alert.type().code(),
                        alert.productId(),
                        alert.providerId(),
                        formatMoney(alert.price()));

        @Nullable Money previousPrice = alert.previousPrice();

        if (previousPrice != null) {
            line += " previousPrice=" + formatMoney(previousPrice);
        }

        return line.replace("\r", "\\r").replace("\n", "\\n");
    }

    private static String formatMoney(Money money) {
        return BigDecimal.valueOf(money.amountMinor(), 2).toPlainString() + " " + money.currency();
    }

    private static boolean needsLineSeparator(Path path) throws IOException {
        try (FileChannel input = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = input.size();

            if (size == 0) {
                return false;
            }

            ByteBuffer lastByte = ByteBuffer.allocate(1);

            if (input.read(lastByte, size - 1) != 1) {
                throw new IOException("Cannot read the last byte of notification file");
            }

            return lastByte.get(0) != '\n';
        } catch (NoSuchFileException exception) {
            return false;
        }
    }
}
