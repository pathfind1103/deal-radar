package academy.dealradar.mandatory.mr2;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Обязательные тесты: выбор лучшего предложения. */
@DisplayName("MR2. Выбор лучшего предложения")
class OfferSelectionTest {

    @Test
    @Disabled("MR2: реализуй тест и удали эту строку")
    @DisplayName("Выбирается минимальная цена")
    void cheapestOfferWins() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR2: реализуй тест и удали эту строку")
    @DisplayName("При равной цене выигрывает меньший срок доставки")
    void deliveryBreaksPriceTie() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR2: реализуй тест и удали эту строку")
    @DisplayName("При полном равенстве выигрывает лексикографически меньший providerId")
    void providerIdBreaksFullTie() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR2: реализуй тест и удали эту строку")
    @DisplayName("Недоступные офферы не участвуют в выборе")
    void unavailableOffersAreIgnored() {
        fail("Тест не реализован");
    }
}
