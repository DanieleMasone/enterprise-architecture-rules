package example.shop.ordering.usecase;

import example.shop.catalog.store.Inventory;

public final class BypassesCatalogApi {

    public boolean reserveWithoutApi() {
        return Inventory.reserve();
    }
}
