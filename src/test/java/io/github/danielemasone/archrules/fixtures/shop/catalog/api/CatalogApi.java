package io.github.danielemasone.archrules.fixtures.shop.catalog.api;

import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;

public final class CatalogApi {

    private CatalogApi() {
    }

    public static String reserve() {
        return StockLedger.reserve();
    }

    public static final class CallsOrders {
        private OrderService backReference;
    }
}
