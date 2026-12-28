package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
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
        service.onTracking(event("stage", "SCHEDULED"));
        assertEquals("RECEIVED", stageOf(service));
        service.onProgress(event("process", "RETRIEVE"));
        assertEquals("TRANSPORT", stageOf(service));
        service.onProgress(event("process", "PROCESS"));
        assertEquals("PRODUCTION", stageOf(service));
        service.onProgress(event("process", "SORT"));
        assertEquals("SHIPPING", stageOf(service));
        service.onTracking(event("stage", "IN_PRODUCTION"));
        assertEquals("SHIPPING", stageOf(service));
        service.onTracking(event("stage", "DELIVERED"));
        assertEquals("DONE", stageOf(service));
        service.onProgress(event("process", "unknown"));
        service.onTracking(null);
        assertEquals("DONE", stageOf(service));
    }
}
