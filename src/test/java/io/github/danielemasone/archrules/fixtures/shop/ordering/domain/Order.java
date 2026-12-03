package io.github.danielemasone.archrules.fixtures.shop.ordering.domain;

import io.github.danielemasone.archrules.fixtures.framework.FrameworkModel;
import io.github.danielemasone.archrules.fixtures.shop.catalog.storage.StockLedger;
import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;
import java.time.Instant;

public final class Order {

    private Instant placedAt;

    public static final class CallsApplication {
        private OrderService service;
    }

    public static final class CallsStorage {
        private StockLedger ledger;
    }

    @FrameworkModel
    public static final class Annotated {
    }
}
