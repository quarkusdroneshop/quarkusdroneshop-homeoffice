package io.quarkusdroneshop.homeoffice.infrastructure;

import io.apicurio.registry.serde.avro.AvroKafkaDeserializer;
import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.kafka.common.header.Headers;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Avro / JSON の Deserializer。レジストリには、つながない (内側の AvroKafkaDeserializer を、差し替える)。 */
class DeserializerTest {

    /** 内側のデシリアライザを、決まった結果を返すものに、差し替える。 */
    private static class Scripted extends AvroKafkaDeserializer<GenericRecord> {
        private final GenericRecord result;
        private final RuntimeException failure;
        boolean closed;
        boolean configured;

        Scripted(GenericRecord result, RuntimeException failure) {
            this.result = result;
            this.failure = failure;
        }

        @Override
        public GenericRecord deserialize(String topic, Headers headers, byte[] data) {
            if (failure != null) {
                throw failure;
            }
            return result;
        }

        @Override
        public void configure(Map<String, ?> configs, boolean isKey) {
            configured = true;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static void inject(Object target, Scripted s) throws Exception {
        Field f = target.getClass().getDeclaredField("avroDeserializer");
        f.setAccessible(true);
        f.set(target, s);
    }

    private static final Schema LINE_ITEM = SchemaBuilder.record("LineItem").fields()
            .optionalString("itemId").optionalString("item").optionalString("name")
            .optionalBytes("price").optionalString("assemblyLine").optionalString("madeBy").endRecord();

    private static final Schema LINE_ITEM_NO_MADE_BY = SchemaBuilder.record("LineItem2").fields()
            .optionalString("itemId").optionalString("item").optionalString("name").endRecord();

    private static Schema event(Schema lineItem) {
        return SchemaBuilder.record("Event").fields()
                .optionalString("eventType").optionalString("orderId").optionalString("orderSource")
                .optionalString("location").optionalString("loyaltyMemberId")
                .name("lineItem").type().optional().type(lineItem).endRecord();
    }

    private static GenericRecord placed(String type, boolean withLineItem, Object price) {
        GenericRecord e = new GenericData.Record(event(LINE_ITEM));
        e.put("eventType", type);
        e.put("orderId", "order-1");
        e.put("orderSource", "WEB");
        e.put("location", "TOKYO");
        e.put("loyaltyMemberId", "m-1");
        if (withLineItem) {
            GenericRecord li = new GenericData.Record(LINE_ITEM);
            li.put("itemId", "item-1");
            li.put("item", "QDC_A101");
            li.put("name", "Drone");
            li.put("price", price);
            li.put("assemblyLine", "QDCA10");
            li.put("madeBy", "kei");
            e.put("lineItem", li);
        }
        return e;
    }

    @Test
    void orderPlacedLineItem() throws Exception {
        OrderPlacedLineItemDeserializer d = new OrderPlacedLineItemDeserializer();
        Scripted s = new Scripted(placed("ORDER_PLACED", true, ByteBuffer.wrap(new BigInteger("13550").toByteArray())), null);
        inject(d, s);
        d.configure(Map.of(), false);
        OrderPlacedLineItem item = d.deserialize("t", new byte[]{1});
        assertEquals("order-1", item.orderId);
        assertEquals("QDC_A101", item.item);
        assertEquals(new BigDecimal("135.50"), item.price);
        assertNull(d.deserialize("t", null));
        d.close();
        assertEquals(true, s.closed);
        assertEquals(true, s.configured);
    }

    @Test
    void orderPlacedPriceVariants() throws Exception {
        OrderPlacedLineItemDeserializer d = new OrderPlacedLineItemDeserializer();
        inject(d, new Scripted(placed("ORDER_PLACED", true, new BigDecimal("1.25")), null));
        assertEquals(new BigDecimal("1.25"), d.deserialize("t", new byte[]{1}).price);
        inject(d, new Scripted(placed("ORDER_PLACED", true, "2.50"), null));
        assertEquals(new BigDecimal("2.50"), d.deserialize("t", new byte[]{1}).price);
        inject(d, new Scripted(placed("ORDER_PLACED", true, "not-a-number"), null));
        assertNull(d.deserialize("t", new byte[]{1}).price);
        inject(d, new Scripted(placed("ORDER_PLACED", true, null), null));
        assertNull(d.deserialize("t", new byte[]{1}).price);
    }

    @Test
    void orderPlacedIgnoresOtherEvents() throws Exception {
        OrderPlacedLineItemDeserializer d = new OrderPlacedLineItemDeserializer();
        inject(d, new Scripted(placed("ORDER_CANCELLED", true, null), null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(placed("ORDER_PLACED", false, null), null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(placed(null, true, null), null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(null, null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(null, new IllegalStateException("bad")));
        assertNull(d.deserialize("t", new byte[]{1}));
    }

    @Test
    void orderUpMessage() throws Exception {
        OrderUpMessageAvroDeserializer d = new OrderUpMessageAvroDeserializer();
        Scripted s = new Scripted(placed("LINE_ITEM_STATUS_CHANGED", true, null), null);
        inject(d, s);
        d.configure(Map.of(), false);
        OrderUpMessage m = d.deserialize("t", new byte[]{1});
        assertEquals("order-1", m.orderId);
        assertEquals("item-1", m.lineItemId);
        assertEquals("kei", m.madeBy);
        assertNull(d.deserialize("t", null));
        d.close();
        assertEquals(true, s.closed);
    }

    @Test
    void orderUpMessageWithoutMadeByField() throws Exception {
        OrderUpMessageAvroDeserializer d = new OrderUpMessageAvroDeserializer();
        GenericRecord e = new GenericData.Record(event(LINE_ITEM_NO_MADE_BY));
        e.put("eventType", "LINE_ITEM_STATUS_CHANGED");
        e.put("orderId", "o2");
        GenericRecord li = new GenericData.Record(LINE_ITEM_NO_MADE_BY);
        li.put("itemId", "i2");
        e.put("lineItem", li);
        inject(d, new Scripted(e, null));
        OrderUpMessage m = d.deserialize("t", new byte[]{1});
        assertEquals("o2", m.orderId);
        assertNull(m.madeBy);
    }

    @Test
    void orderUpIgnoresOtherEvents() throws Exception {
        OrderUpMessageAvroDeserializer d = new OrderUpMessageAvroDeserializer();
        inject(d, new Scripted(placed("ORDER_PLACED", true, null), null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(placed("LINE_ITEM_STATUS_CHANGED", false, null), null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(placed(null, true, null), null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(null, null));
        assertNull(d.deserialize("t", new byte[]{1}));
        inject(d, new Scripted(null, new IllegalStateException("bad")));
        assertNull(d.deserialize("t", new byte[]{1}));
    }

    @Test
    void genericRecord() throws Exception {
        GenericRecordAvroDeserializer d = new GenericRecordAvroDeserializer();
        GenericRecord rec = placed("ORDER_PLACED", true, null);
        Scripted s = new Scripted(rec, null);
        inject(d, s);
        d.configure(Map.of(), true);
        assertNotNull(d.deserialize("t", new byte[]{1}));
        assertNull(d.deserialize("t", null));
        inject(d, new Scripted(null, new IllegalStateException("broken")));
        assertNull(d.deserialize("t", new byte[]{1, 2}));
        d.close();
    }

    @Test
    void orderRecordSkipsBrokenJson() {
        OrderRecordDeserializer d = new OrderRecordDeserializer();
        assertNull(d.deserialize("t", "{ not json".getBytes(StandardCharsets.UTF_8)));
        assertNotNull(d.deserialize("t", "{\"orderId\":\"x\"}".getBytes(StandardCharsets.UTF_8)));
    }
}
