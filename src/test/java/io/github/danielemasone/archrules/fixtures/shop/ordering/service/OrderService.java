package io.github.danielemasone.archrules.fixtures.shop.ordering.service;

import io.github.danielemasone.archrules.fixtures.shop.catalog.api.CatalogApi;
import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.misc.Unassigned;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.impl.OrderDelegate;

public final class OrderService {

    public String placeOrder() {
        return CatalogApi.reserve();
    }

    public static final class CallsInternal {
        public String reserveWithoutTheApi() {
            return StockLedger.reserve();
        }
    }

    public static final class CallsUnassigned {
        public String lookup() {
            return Unassigned.lookup();
        }
    }

    public static final class CallsSiblingPackage {
        private OrderDelegate delegate;
    }

    public static final class UsesOwnPackage {
        private OrderService owner;
    }
}
