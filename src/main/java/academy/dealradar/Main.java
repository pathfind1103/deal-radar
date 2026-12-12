package academy.dealradar;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Точка входа в Deal Radar. */
public final class Main {

    private static final Logger LOG = LoggerFactory.getLogger(Main.class);

    private Main() {}

    public static void main(String[] args) {
        LOG.debug("Аргументы запуска: {}", String.join(" ", args));

        // TODO: разобрать параметры, опросить провайдеров, выбрать лучшее предложение.
        System.out.println("Deal Radar — шаблон проекта Т-Академии.");
        System.out.println("Ничего ещё не реализовано. Начни с README.");
    }
}
