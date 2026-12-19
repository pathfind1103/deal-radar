package academy.dealradar.service;

import academy.dealradar.config.ProductConfig;
import academy.dealradar.model.Alert;
import academy.dealradar.model.Money;
import academy.dealradar.model.Offer;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Создаёт алерты при достижении целевой цены и снижении относительно предыдущей. */
public class AlertService {

    public List<Alert> createAlerts(ProductConfig product, Offer bestOffer, @Nullable Money previousPrice) {

        if (product == null) {
            throw new IllegalArgumentException("Product must not be null");
        }

        if (bestOffer == null) {
            throw new IllegalArgumentException("Best offer must not be null");
        }

        if (!product.id().equals(bestOffer.productId())) {
            throw new IllegalArgumentException("Offer must belong to the specified product");
        }

        List<Alert> alerts = new ArrayList<>(2);
        Money price = bestOffer.price();

        if (price.amountMinor() <= product.targetPriceMinor()) {
            alerts.add(new Alert(Alert.Type.TARGET_PRICE_REACHED, product.id(), bestOffer.providerId(), price, null));
        }

        if (previousPrice != null
                && price.currency().equals(previousPrice.currency())
                && price.amountMinor() < previousPrice.amountMinor()) {
            alerts.add(new Alert(Alert.Type.PRICE_DROP, product.id(), bestOffer.providerId(), price, previousPrice));
        }

        return List.copyOf(alerts);
    }
}
