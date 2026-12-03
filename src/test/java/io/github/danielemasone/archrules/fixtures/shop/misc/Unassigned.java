package io.github.danielemasone.archrules.fixtures.shop.misc;

import io.github.danielemasone.archrules.fixtures.shop.ordering.service.OrderService;

public final class Unassigned {

    public static final class CallsOrdering {
        private OrderService orderService;
    }


    public static String lookup() {
        return "unknown owner";
    }
}
