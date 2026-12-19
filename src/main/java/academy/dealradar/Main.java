package academy.dealradar;

import academy.dealradar.cli.DealRadarCommand;
import academy.dealradar.config.JsonConfigLoader;
import academy.dealradar.exception.UserInputException;
import academy.dealradar.history.PriceHistoryStore;
import academy.dealradar.notification.FileNotifier;
import academy.dealradar.provider.ProviderAAdapter;
import academy.dealradar.provider.ProviderAdapter;
import academy.dealradar.provider.ProviderBAdapter;
import academy.dealradar.provider.ProviderCAdapter;
import academy.dealradar.provider.ProviderHttpClient;
import academy.dealradar.report.ReportWriter;
import academy.dealradar.service.AlertService;
import academy.dealradar.service.DealRadarApplicationService;
import academy.dealradar.service.DealRadarService;
import academy.dealradar.service.OfferSelector;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Clock;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

/** Создаёт компоненты приложения и запускает обработку CLI. */
public final class Main {

    private static final Logger LOG = LoggerFactory.getLogger(Main.class);

    private Main() {}

    public static void main(String[] args) {
        int exitCode;

        try (HttpClient httpClient = HttpClient.newHttpClient()) {
            CommandLine commandLine = createCommandLine(httpClient);
            exitCode = commandLine.execute(args);
        }

        System.exit(exitCode);
    }

    private static CommandLine createCommandLine(HttpClient httpClient) {
        ObjectMapper objectMapper = new ObjectMapper();
        JsonConfigLoader configLoader = new JsonConfigLoader(objectMapper);
        ProviderHttpClient providerHttpClient = new ProviderHttpClient(httpClient);

        Map<String, ProviderAdapter> providerAdapters = Map.of(
                "provider-a", new ProviderAAdapter(objectMapper),
                "provider-b", new ProviderBAdapter(objectMapper),
                "provider-c", new ProviderCAdapter(objectMapper));

        DealRadarService dealRadarService =
                new DealRadarService(configLoader, providerHttpClient, providerAdapters, new OfferSelector());

        DealRadarApplicationService applicationService = new DealRadarApplicationService(
                configLoader,
                dealRadarService,
                new PriceHistoryStore(objectMapper),
                new AlertService(),
                Clock.systemUTC());

        DealRadarCommand command =
                new DealRadarCommand(applicationService, new ReportWriter(objectMapper), new FileNotifier());

        CommandLine commandLine = new CommandLine(command);

        commandLine.setExecutionExceptionHandler((exception, currentCommand, parseResult) -> {
            if (exception instanceof UserInputException || exception instanceof IOException) {
                var errorOutput = currentCommand.getErr();
                errorOutput.println("Error: " + exception.getMessage());
                errorOutput.flush();

                LOG.debug("Application command failed", exception);

                return exception instanceof UserInputException
                        ? CommandLine.ExitCode.USAGE
                        : CommandLine.ExitCode.SOFTWARE;
            }

            LOG.error("Unexpected application error", exception);
            return CommandLine.ExitCode.SOFTWARE;
        });

        return commandLine;
    }
}
