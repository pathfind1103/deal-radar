package academy.dealradar.cli;

import academy.dealradar.exception.UserInputException;
import academy.dealradar.model.Alert;
import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import academy.dealradar.model.ProductCheckResult;
import academy.dealradar.model.ProviderError;
import academy.dealradar.model.RunReport;
import academy.dealradar.notification.FileNotifier;
import academy.dealradar.report.ReportWriter;
import academy.dealradar.service.DealRadarApplicationService;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;

/** Принимает параметры CLI и выводит результаты проверки цен. */
@CommandLine.Command(name = "deal-radar", description = "Поиск лучших предложений и отслеживание цен")
public class DealRadarCommand implements Callable<Integer> {

    private static final String DEFAULT_HISTORY_FILE = "price-history.jsonl";

    @Nullable
    @CommandLine.Option(names = "--config", required = true, paramLabel = "<file>", description = "Путь к JSON-конфигу")
    private Path configPath;

    @Nullable
    @CommandLine.ArgGroup(exclusive = true, multiplicity = "1")
    private ProductSelection selection;

    @CommandLine.Option(
            names = "--history-file",
            defaultValue = DEFAULT_HISTORY_FILE,
            paramLabel = "<file>",
            description = "Файл истории цен (по умолчанию: ${DEFAULT-VALUE})")
    private Path historyPath = Path.of(DEFAULT_HISTORY_FILE);

    @Nullable
    @CommandLine.Option(
            names = "--provider-budget-ms",
            paramLabel = "<ms>",
            description = "Общий лимит HTTP-времени каждого провайдера на весь запуск, мс")
    private Long providerBudgetMs;

    @Nullable
    @CommandLine.Option(names = "--json-report", paramLabel = "<file>", description = "Сохранить JSON-отчёт")
    private Path jsonReportPath;

    @Nullable
    @CommandLine.Option(names = "--markdown-report", paramLabel = "<file>", description = "Сохранить Markdown-отчёт")
    private Path markdownReportPath;

    @Nullable
    @CommandLine.Option(
            names = "--notify-file",
            paramLabel = "<file>",
            description = "Дописывать алерты в файл уведомлений")
    private Path notifyFile;

    @SuppressWarnings("unused")
    @CommandLine.Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Показать справку")
    private boolean helpRequested;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec = CommandLine.Model.CommandSpec.create();

    private final DealRadarApplicationService service;
    private final ReportWriter reportWriter;
    private final FileNotifier fileNotifier;

    public DealRadarCommand(DealRadarApplicationService service, ReportWriter reportWriter, FileNotifier fileNotifier) {

        if (service == null) {
            throw new IllegalArgumentException("Application service must not be null");
        }

        if (reportWriter == null) {
            throw new IllegalArgumentException("Report writer must not be null");
        }

        if (fileNotifier == null) {
            throw new IllegalArgumentException("File notifier must not be null");
        }

        this.service = service;
        this.reportWriter = reportWriter;
        this.fileNotifier = fileNotifier;
    }

    @Override
    public Integer call() throws IOException {
        @Nullable Path path = configPath;
        @Nullable ProductSelection selected = selection;

        if (path == null || selected == null) {
            throw new UserInputException("Option --config and exactly one of --product or --all are required");
        }

        validatePaths(path);

        RunReport report;

        if (selected.all) {
            report = service.checkAll(path, historyPath, providerBudgetMs);
        } else {
            @Nullable String requestedProductId = selected.productId;

            if (requestedProductId == null || requestedProductId.isBlank()) {
                throw new UserInputException("Product ID must not be null or blank");
            }

            report = service.checkProduct(path, requestedProductId, historyPath, providerBudgetMs);
        }

        printReport(report);
        writeOutputs(report);

        return report.isSuccessful() ? CommandLine.ExitCode.OK : CommandLine.ExitCode.SOFTWARE;
    }

    private void writeOutputs(RunReport report) throws IOException {
        @Nullable Path jsonPath = jsonReportPath;
        @Nullable Path markdownPath = markdownReportPath;
        @Nullable Path notificationPath = notifyFile;

        if (jsonPath != null) {
            reportWriter.writeJson(report, jsonPath);
        }

        if (markdownPath != null) {
            reportWriter.writeMarkdown(report, markdownPath);
        }

        if (notificationPath != null) {
            fileNotifier.notifyAlerts(report, notificationPath);
        }
    }

    private void printReport(RunReport report) {
        PrintWriter output = commandSpec.commandLine().getOut();
        PrintWriter errorOutput = commandSpec.commandLine().getErr();

        for (ProductCheckResult product : report.products()) {
            printProduct(output, errorOutput, product);
            output.println();
        }

        for (Alert alert : report.alerts()) {
            String description =
                    alert.type() == Alert.Type.TARGET_PRICE_REACHED ? "Цена не выше целевой" : "Цена снизилась";

            output.printf(
                    "Алерт %s: %s; товар '%s'; провайдер '%s'; цена %s%n",
                    alert.type().code(),
                    description,
                    alert.productId(),
                    alert.providerId(),
                    formatMoney(alert.price()));
        }

        output.flush();
        errorOutput.flush();
    }

    private static void printProduct(PrintWriter output, PrintWriter errorOutput, ProductCheckResult product) {

        for (ProviderError error : product.providerErrors()) {
            errorOutput.printf(
                    "Ошибка провайдера '%s' для товара '%s': %s%n",
                    error.providerId(), product.productId(), error.message());
        }

        if (!product.isSuccessful()) {
            errorOutput.printf(
                    "Не удалось получить данные ни от одного провайдера для товара '%s'.%n", product.productId());
            return;
        }

        output.printf(
                "Товар '%s'. Успешно обработано провайдеров: %d%n",
                product.productId(), product.successfulProviderCount());

        @Nullable Offer bestOffer = product.bestOffer().orElse(null);

        if (bestOffer != null) {
            printOffer(output, bestOffer);
        } else {
            output.printf("Подходящих предложений для товара '%s' не найдено.%n", product.productId());
        }
    }

    private static void printOffer(PrintWriter output, Offer offer) {
        output.printf("Лучшее предложение для товара '%s':%n", offer.productId());
        output.printf("Провайдер: %s%n", offer.providerId());
        output.printf("Название: %s%n", offer.title());
        output.printf("Цена: %s%n", formatMoney(offer.price()));
        output.printf("Доставка: %d дн.%n", offer.deliveryDays());
        output.printf("Ссылка: %s%n", offer.url());
    }

    private static String formatMoney(Money money) {
        return BigDecimal.valueOf(money.amountMinor(), 2).toPlainString() + " " + money.currency();
    }

    private void validatePaths(Path config) throws IOException {
        List<Path> paths = new ArrayList<>();
        paths.add(config.toAbsolutePath().normalize());

        addOutputPath(paths, historyPath);
        addOutputPath(paths, jsonReportPath);
        addOutputPath(paths, markdownReportPath);
        addOutputPath(paths, notifyFile);
    }

    private static void addOutputPath(List<Path> paths, @Nullable Path path) throws IOException {
        if (path == null) {
            return;
        }

        Path target = path.toAbsolutePath().normalize();
        validateFilePath(target);

        for (Path existing : paths) {
            boolean sameFile = Files.exists(target) && Files.exists(existing) && Files.isSameFile(target, existing);

            if (target.startsWith(existing) || existing.startsWith(target) || sameFile) {
                throw new UserInputException(
                        "Paths must refer to separate files: '%s' and '%s'".formatted(existing, target));
            }
        }

        paths.add(target);
    }

    private static void validateFilePath(Path target) {
        if (Files.isDirectory(target)) {
            throw new UserInputException("Output path points to a directory: %s".formatted(target));
        }

        @Nullable Path ancestor = target.getParent();

        while (ancestor != null && Files.notExists(ancestor)) {
            ancestor = ancestor.getParent();
        }

        if (ancestor == null || !Files.isDirectory(ancestor)) {
            throw new UserInputException("Output parent path must point to a directory: %s".formatted(target));
        }
    }

    private static final class ProductSelection {

        @Nullable
        @CommandLine.Option(
                names = "--product",
                required = true,
                paramLabel = "<id>",
                description = "Проверить товар из конфига")
        private String productId;

        @CommandLine.Option(names = "--all", required = true, description = "Проверить все товары из конфига")
        private boolean all;
    }
}
