package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.reactive.messaging.kafka.Record;
import io.smallrye.reactive.messaging.memory.TestOutgoing;
import io.smallrye.reactive.messaging.memory.TestingConnector;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import jakarta.inject.Inject;
import org.apache.avro.generic.GenericRecord;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    void restockIsSentAsARequest() {
        assertTrue(resource.restockPart("CAMERA_4K", 8, 60).success);
        assertEquals("CAMERA_4K", last("parts-restock").get("partId").toString());
        assertEquals(8, last("parts-restock").get("quantity"));
        assertEquals(60, last("parts-restock").get("restockSeconds"));

        assertTrue(resource.restockInventoryItem("QDC_A101", 0).success);
        assertEquals("QDC_A101", last("inventory-restock").get("item").toString());
        assertEquals(0, last("inventory-restock").get("quantity"));
    }
}
