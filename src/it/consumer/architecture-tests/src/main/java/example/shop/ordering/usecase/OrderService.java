package example.shop.ordering.usecase;

import example.shop.catalog.api.CatalogApi;
import example.shop.ordering.model.Order;

public final class OrderService {

    public boolean submit(Order order) {
        return !order.item().isBlank() && CatalogApi.reserveItem();
    }
}
