package io.quarkusdroneshop.homeoffice.infrastructure;

import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StockStoreTest {

    private static final Schema ITEM = SchemaBuilder.record("Item").fields()
            .requiredString("item").requiredLong("quantity").endRecord();
    private static final Schema PART = SchemaBuilder.record("Part").fields()
            .requiredString("partId").requiredInt("quantity").requiredInt("restockSeconds").endRecord();

    private static GenericData.Record item(String id, long quantity) {
        GenericData.Record r = new GenericData.Record(ITEM);
        r.put("item", id);
        r.put("quantity", quantity);
        return r;
    }

    @Test
    void latestValuePerKeyIsKeptInKeyOrder() {
        StockStore store = new StockStore();
        store.onComponentStock(item("QDC_A102", 5));
        store.onComponentStock(item("QDC_A101", 9));
        store.onComponentStock(item("QDC_A102", 3));
        assertEquals(2, store.items().size());
        assertEquals("QDC_A101", store.items().get(0).item);
        assertEquals(3, store.items().get(1).inStockQuantity);

        GenericData.Record part = new GenericData.Record(PART);
        part.put("partId", "FRAME_S");
        part.put("quantity", 7);
        part.put("restockSeconds", 120);
        store.onPartsStock(part);
        assertEquals(7, store.parts().get(0).quantity);
        assertEquals(120, store.parts().get(0).restockSeconds);
    }

    @Test
    void unreadableRecordsAreIgnored() {
        StockStore store = new StockStore();
        store.onComponentStock(null);
        store.onPartsStock(null);
        store.onPartsStock(new GenericData.Record(PART));
        assertTrue(store.items().isEmpty());
        assertTrue(store.parts().isEmpty());
    }
}
