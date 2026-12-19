package academy.dealradar.cli;

import academy.dealradar.exception.UserInputException;
import academy.dealradar.model.Offer;
import academy.dealradar.model.ProductCheckResult;
import academy.dealradar.model.ProviderError;
import academy.dealradar.service.DealRadarService;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;

/** Принимает параметры CLI и выводит результат поиска предложения. */
@CommandLine.Command(
    name = "deal-radar",
    description = "Поиск лучшего предложения для товара")
public class DealRadarCommand implements Callable<Integer> {

    @Nullable
    @CommandLine.Option(
        names = "--config",
        required = true,
        paramLabel = "<file>",
        description = "Путь к JSON-конфигу")
    private Path configPath;

    @Nullable
    @CommandLine.Option(
            names = "--product",
            required = true,
            paramLabel = "<id>",
            description = "Идентификатор товара из конфига")
    private String productId;

    @SuppressWarnings("unused")
    @CommandLine.Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Показать справку")
    private boolean helpRequested;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec = CommandLine.Model.CommandSpec.create();

    private final DealRadarService service;

    public DealRadarCommand(DealRadarService service) {
        if (service == null) {
            throw new IllegalArgumentException("Deal Radar service must not be null");
        }

        this.service = service;
    }

    @Override
    public Integer call() throws IOException {
        @Nullable Path path = configPath;
        @Nullable String requestedProductId = productId;

        if (path == null || requestedProductId == null) {
            throw new UserInputException("Options --config and --product are required");
        }

        ProductCheckResult result = service.checkProduct(path, requestedProductId);

        PrintWriter output = commandSpec.commandLine().getOut();
        PrintWriter errorOutput = commandSpec.commandLine().getErr();

        for (ProviderError error : result.providerErrors()) {
            errorOutput.printf("Ошибка провайдера '%s': %s%n", error.providerId(), error.message());
        }

        errorOutput.flush();

        if (!result.isSuccessful()) {
            errorOutput.printf(
                    "Не удалось получить данные ни от одного провайдера для товара '%s'.%n", requestedProductId);
            errorOutput.flush();

            return CommandLine.ExitCode.SOFTWARE;
        }

        output.printf("Успешно обработано провайдеров: %d%n", result.successfulProviderCount());

        Optional<Offer> bestOffer = result.bestOffer();

        if (bestOffer.isPresent()) {
            printOffer(output, bestOffer.get());
        } else {
            output.printf("Подходящих предложений для товара '%s' не найдено.%n", requestedProductId);
        }

        output.flush();
        return CommandLine.ExitCode.OK;
    }

    private static void printOffer(PrintWriter output, Offer offer) {
        BigDecimal price = BigDecimal.valueOf(offer.price().amountMinor(), 2);

        output.printf("Лучшее предложение для товара '%s':%n", offer.productId());
        output.printf("Провайдер: %s%n", offer.providerId());
        output.printf("Название: %s%n", offer.title());
        output.printf("Цена: %s %s%n", price.toPlainString(), offer.price().currency());
        output.printf("Доставка: %d дн.%n", offer.deliveryDays());
        output.printf("Ссылка: %s%n", offer.url());
    }
}
