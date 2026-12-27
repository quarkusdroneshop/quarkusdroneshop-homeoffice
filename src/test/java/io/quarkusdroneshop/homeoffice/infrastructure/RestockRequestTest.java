package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkusdroneshop.homeoffice.viewmodels.RestockOrder;
import io.smallrye.reactive.messaging.kafka.Record;
import io.smallrye.reactive.messaging.memory.TestOutgoing;
import io.smallrye.reactive.messaging.memory.TestingConnector;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import jakarta.inject.Inject;
import org.apache.avro.generic.GenericRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class RestockRequestTest {

    @Inject
    OrdersResource resource;

    @Inject
    @Connector("smallrye-testing")
    TestingConnector connector;

    private GenericRecord last(String channel) {
        TestOutgoing<Record<String, GenericRecord>> sink = connector.sink(channel);
        return sink.sent().get(sink.sent().size() - 1).getPayload().value();
    }

    @Inject
    RestockOrderStore store;

    @Test
    void restockIsSentToProductionControlAsARequest() {
        assertTrue(resource.requestRestock("PART", "CAMERA_4K", 8, "急ぎ").success);
        assertEquals("CAMERA_4K", last("restock-order").get("itemId").toString());
        assertEquals("PART", last("restock-order").get("kind").toString());
        assertEquals(8, last("restock-order").get("quantity"));
        String id = last("restock-order").get("requestId").toString();
        assertEquals("PENDING", state(id));

        store.put(new RestockOrder(id, "PART", "CAMERA_4K", 8, null, "APPROVED", "2026-12-27T00:00:00Z", null));
        store.put(new RestockOrder(id, "PART", "CAMERA_4K", 8, null, "PENDING", "2026-12-27T00:00:00Z", null));
        assertEquals("APPROVED", state(id));
    }

    @Test
    void invalidRequestsAreRejected() {
        assertFalse(resource.requestRestock("OTHER", "CAMERA_4K", 1, null).success);
        assertFalse(resource.requestRestock("PART", null, 1, null).success);
        assertFalse(resource.requestRestock("PART", "A\"}", 1, null).success);
        assertFalse(resource.requestRestock("ITEM", "QDC_A101", 0, null).success);
    }

    private String state(String id) {
        return resource.restockOrders().stream().filter(o -> o.requestId.equals(id)).findFirst().orElseThrow().state;
    }
}
