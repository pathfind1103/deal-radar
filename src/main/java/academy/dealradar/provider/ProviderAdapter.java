package academy.dealradar.provider;

import academy.dealradar.model.Offer;
import java.io.IOException;
import java.util.List;

/** Преобразует ответ провайдера в список предложений. */
public interface ProviderAdapter {
    List<Offer> adapt(String body, String productId, String providerId) throws IOException;
}
