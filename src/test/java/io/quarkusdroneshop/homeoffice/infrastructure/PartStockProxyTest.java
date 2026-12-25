package io.quarkusdroneshop.homeoffice.infrastructure;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class PartStockProxyTest {

    private final OrdersResource resource = new OrdersResource();

    @Test
    void restockRejectsBadInputBeforeCallingInventory() {
        assertFalse(resource.restockPart(null, 1, null).success);
        assertFalse(resource.restockPart("A\"}", 1, null).success);
        assertFalse(resource.restockPart("CAMERA_4K", -1, null).success);
        assertFalse(resource.restockPart("CAMERA_4K", 1, -1).success);
    }
}
