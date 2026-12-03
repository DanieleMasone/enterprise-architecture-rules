package example.shop.catalog.api;

import example.shop.catalog.store.Inventory;

public final class CatalogApi {

    private CatalogApi() {
    }

    public static boolean reserveItem() {
        return Inventory.reserve();
    }
}
