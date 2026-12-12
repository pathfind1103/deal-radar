package academy.dealradar.mandatory.mr1;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Обязательные тесты: конфиг и первый провайдер. */
@DisplayName("MR1. Конфиг и один провайдер")
class ConfigAndProviderTest {

    @Test
    @Disabled("MR1: реализуй тест и удали эту строку")
    @DisplayName("Пустой список товаров или провайдеров отклоняется")
    void emptyProductsOrProvidersAreRejected() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR1: реализуй тест и удали эту строку")
    @DisplayName("timeoutMs <= 0 и retryCount < 0 отклоняются")
    void invalidTimeoutOrRetryIsRejected() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR1: реализуй тест и удали эту строку")
    @DisplayName("Отрицательная цена и пустая валюта отклоняются")
    void invalidMoneyIsRejected() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR1: реализуй тест и удали эту строку")
    @DisplayName("Запрос к одному провайдеру выполняется, ответ превращается в Offer")
    void singleProviderResponseBecomesOffer() {
        fail("Тест не реализован");
    }
}
