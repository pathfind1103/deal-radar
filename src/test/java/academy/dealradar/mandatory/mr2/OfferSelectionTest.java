package academy.dealradar.mandatory.mr2;

import static org.junit.jupiter.api.Assertions.assertEquals;

import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import academy.dealradar.service.OfferSelector;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Обязательные тесты: выбор лучшего предложения. */
@DisplayName("MR2. Выбор лучшего предложения")
class OfferSelectionTest {

    private final OfferSelector selector = new OfferSelector();

    @Test
    @DisplayName("Выбирается минимальная цена")
    void cheapestOfferWins() {
        Offer expensive = offer("provider-a", 749000, "RUB", 2, true);
        Offer cheapest = offer("provider-b", 739000, "RUB", 5, true);
        Offer foreignCurrency = offer("provider-c", 100, "USD", 1, true);

        Optional<Offer> result = selector.selectBest(List.of(expensive, cheapest, foreignCurrency), "RUB");

        assertEquals(Optional.of(cheapest), result);
    }

    @Test
    @DisplayName("При равной цене выигрывает меньший срок доставки")
    void deliveryBreaksPriceTie() {
        Offer slower = offer("provider-a", 739000, "RUB", 5, true);
        Offer faster = offer("provider-c", 739000, "RUB", 3, true);
        Offer expensive = offer("provider-b", 749000, "RUB", 1, true);

        assertEquals(Optional.of(faster), selector.selectBest(List.of(slower, faster, expensive), "RUB"));

        assertEquals(Optional.of(faster), selector.selectBest(List.of(expensive, faster, slower), "RUB"));
    }

    @Test
    @DisplayName("При полном равенстве выигрывает лексикографически меньший providerId")
    void providerIdBreaksFullTie() {
        Offer providerA = offer("provider-a", 739000, "RUB", 3, true);
        Offer providerB = offer("provider-b", 739000, "RUB", 3, true);
        Offer providerC = offer("provider-c", 739000, "RUB", 3, true);

        assertEquals(Optional.of(providerA), selector.selectBest(List.of(providerC, providerB, providerA), "RUB"));

        assertEquals(Optional.of(providerA), selector.selectBest(List.of(providerA, providerB, providerC), "RUB"));
    }

    @Test
    @DisplayName("Недоступные офферы не участвуют в выборе")
    void unavailableOffersAreIgnored() {
        Offer unavailable = offer("provider-c", 0, "RUB", 1, false);
        Offer available = offer("provider-a", 1000, "RUB", 5, true);
        Offer foreignCurrency = offer("provider-b", 100, "USD", 1, true);

        assertEquals(Optional.of(available), selector.selectBest(List.of(unavailable, available), "RUB"));

        assertEquals(Optional.empty(), selector.selectBest(List.of(unavailable), "RUB"));
        assertEquals(Optional.empty(), selector.selectBest(List.of(foreignCurrency), "RUB"));
        assertEquals(Optional.empty(), selector.selectBest(List.of(), "RUB"));
    }

    private static Offer offer(
            String providerId, long amountMinor, String currency, int deliveryDays, boolean available) {
        return new Offer(
                "headphones-x",
                providerId,
                "Наушники X",
                new Money(amountMinor, currency),
                URI.create("https://" + providerId + ".example/headphones-x"),
                available,
                deliveryDays);
    }
}
