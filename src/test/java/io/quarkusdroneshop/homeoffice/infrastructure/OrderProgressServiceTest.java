package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.junit.jupiter.api.Test;

class OrderProgressServiceTest {

    private static GenericRecord event(String field, String value) {
        GenericRecord record = new GenericData.Record(SchemaBuilder.record("E").fields()
                .requiredString("orderId").requiredString(field).endRecord());
        record.put("orderId", "o1");
        record.put(field, value);
        return record;
    }

    private static String stageOf(OrderProgressService service) {
        return service.stages().get(0).stage;
    }

    @Test
    void movesForwardThroughTheFiveStages() {
        OrderProgressService service = new OrderProgressService();
        service.onTracking(Message.of(event("stage", "SCHEDULED")));
        assertEquals("RECEIVED", stageOf(service));
        service.onProgress(event("process", "RETRIEVE"));
        assertEquals("TRANSPORT", stageOf(service));
        service.onProgress(event("process", "PROCESS"));
        assertEquals("PRODUCTION", stageOf(service));
        service.onProgress(event("process", "SORT"));
        assertEquals("SHIPPING", stageOf(service));
        service.onTracking(Message.of(event("stage", "IN_PRODUCTION")));
        assertEquals("SHIPPING", stageOf(service));
        assertNull(service.stages().get(0).finishedAt);
        service.onTracking(Message.of(event("stage", "DELIVERED")));
        assertEquals("DONE", stageOf(service));
        assertNotNull(service.stages().get(0).finishedAt);
        service.onProgress(event("process", "unknown"));
        service.onProgress(null);
        assertEquals("DONE", stageOf(service));
    }
}
