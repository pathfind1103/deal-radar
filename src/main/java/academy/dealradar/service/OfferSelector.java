package academy.dealradar.service;

import academy.dealradar.model.Offer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Выбирает лучшее доступное предложение в нужной валюте. */
public class OfferSelector {

    private static final Comparator<Offer> BEST_OFFER_ORDER = Comparator.comparingLong(
                    (Offer offer) -> offer.price().amountMinor())
            .thenComparingInt(Offer::deliveryDays)
            .thenComparing(Offer::providerId);

    public Optional<Offer> selectBest(List<Offer> offers, String currency) {
        if (offers == null) {
            throw new IllegalArgumentException("Offers must not be null");
        }

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency must not be null or blank");
        }

        String normalizedCurrency = currency.strip().toUpperCase(Locale.ROOT);

        return offers.stream()
                .filter(Offer::available)
                .filter(offer -> offer.price().currency().equals(normalizedCurrency))
                .min(BEST_OFFER_ORDER);
    }
}
