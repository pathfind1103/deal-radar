package academy.dealradar.mandatory.mr3;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Обязательные тесты: алерты, история цен, отчёты и коды возврата. */
@DisplayName("MR3. Алерты, история, отчёты")
class AlertsAndReportTest {

    @Test
    @Disabled("MR3: реализуй тест и удали эту строку")
    @DisplayName("Цена не выше целевой поднимает алерт target_price_reached")
    void targetPriceAlertIsRaised() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR3: реализуй тест и удали эту строку")
    @DisplayName("Цена ниже предыдущей поднимает алерт price_drop")
    void priceDropAlertIsRaised() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR3: реализуй тест и удали эту строку")
    @DisplayName("История цен создаётся, дополняется и отдаёт предыдущую лучшую цену")
    void priceHistoryIsPersisted() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR3: реализуй тест и удали эту строку")
    @DisplayName("JSON-отчёт содержит все обязательные поля")
    void jsonReportIsComplete() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR3: реализуй тест и удали эту строку")
    @DisplayName("Алерт с --notify-file: файл создан или дополнен, в нём товар, цена и провайдер")
    void notificationFileIsWritten() {
        fail("Тест не реализован");
    }

    @Test
    @Disabled("MR3: реализуй тест и удали эту строку")
    @DisplayName("Коды возврата: 0 при частичной деградации, 2 при некорректном вызове")
    void exitCodesFollowTheContract() {
        fail("Тест не реализован");
    }
}
