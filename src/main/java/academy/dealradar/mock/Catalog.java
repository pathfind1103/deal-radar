package academy.dealradar.mock;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Данные mock-сервера: что каждый партнёр отвечает по каждому товару.
 *
 * <p>Цены подобраны так, чтобы проверить все три развязки при выборе лучшего предложения: {@code headphones-x} — равная
 * цена, побеждает быстрая доставка; {@code laptop-pro} — товара нет в наличии у c; {@code coffee-machine} — полное
 * равенство, побеждает меньший providerId.
 */
public final class Catalog {

    /** Предложение одного партнёра по одному товару. Цена — целое число копеек. */
    public record Entry(long priceMinor, int deliveryDays, boolean available) {}

    public static final List<String> PRODUCTS = List.of("headphones-x", "laptop-pro", "coffee-machine");

    private static final Map<String, Map<String, Entry>> DATA = Map.of(
            "headphones-x",
                    Map.of(
                            "a", new Entry(749_000L, 2, true),
                            "b", new Entry(739_000L, 5, true),
                            "c", new Entry(739_000L, 3, true)),
            "laptop-pro",
                    Map.of(
                            "a", new Entry(12_990_000L, 7, true),
                            "b", new Entry(12_490_000L, 10, true),
                            "c", new Entry(12_100_000L, 1, false)),
            "coffee-machine",
                    Map.of(
                            "a", new Entry(3_490_000L, 3, true),
                            "b", new Entry(3_490_000L, 3, true),
                            "c", new Entry(3_990_000L, 1, true)));

    private Catalog() {}

    /** Возвращает предложение партнёра по товару или {@code null}, если такого товара у него нет. */
    public static @Nullable Entry find(String product, String provider) {
        var byProvider = DATA.get(product);
        return byProvider == null ? null : byProvider.get(provider);
    }

    public static String title(String product, String provider) {
        return switch (product) {
            case "headphones-x" -> "Наушники X (" + provider + ")";
            case "laptop-pro" -> "Ноутбук Pro (" + provider + ")";
            case "coffee-machine" -> "Кофемашина (" + provider + ")";
            default -> product;
        };
    }
}
