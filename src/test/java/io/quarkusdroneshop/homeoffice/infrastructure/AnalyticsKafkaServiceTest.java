package io.quarkusdroneshop.homeoffice.infrastructure;

import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kafka (Avro) の、分析用トピックの受け口。AnalyticsService を、直接つないで、変換と、受け渡しを確かめる。 */
class AnalyticsKafkaServiceTest {

    private AnalyticsKafkaService service;
    private AnalyticsService analytics;

    @BeforeEach
    void setUp() {
        analytics = new AnalyticsService();
        service = new AnalyticsKafkaService();
        service.analyticsService = analytics;
    }

    private static final Schema TREND = SchemaBuilder.record("Trend").fields()
            .optionalString("item").optionalLong("windowStart").optionalLong("windowEnd").optionalLong("orderCount")
            .optionalBytes("revenue").optionalString("assemblyLine").optionalString("location").endRecord();

    private static GenericRecord trend(String item, Object revenue) {
        GenericRecord r = new GenericData.Record(TREND);
        r.put("item", item);
        r.put("windowStart", 1000L);
        r.put("windowEnd", 2000L);
        r.put("orderCount", 3L);
        r.put("revenue", revenue);
        r.put("assemblyLine", "QDCA10");
        r.put("location", "TOKYO");
        return r;
    }

    private static ByteBuffer money(long cents) {
        return ByteBuffer.wrap(BigInteger.valueOf(cents).toByteArray());
    }

    @Test
    void salesTrends() {
        service.onSalesTrend5m(null);
        service.onSalesTrendDaily(null);
        service.onSalesTrend5m(trend("QDC_A101", money(12345)));
        service.onSalesTrendDaily(trend("QDC_A101", money(500)));
        service.onSalesTrendDaily(trend("QDC_A102", null));
        assertEquals(1, analytics.getSalesTrends5m().size());
        assertEquals(123.45, analytics.getSalesTrends5m().get(0).revenue, 0.001);
        assertEquals(2, analytics.getSalesTrendsDaily().size());
    }

    @Test
    void salesTrendWithNullItemIsSkipped() {
        service.onSalesTrend5m(trend(null, money(1)));
        service.onSalesTrendDaily(trend(null, money(1)));
        assertTrue(analytics.getSalesTrends5m().isEmpty());
        assertTrue(analytics.getSalesTrendsDaily().isEmpty());
    }

    @Test
    void salesTrendBrokenRecordBecomesUnknown() {
        GenericRecord broken = trend("QDC_A101", "not-a-buffer");
        service.onSalesTrendDaily(broken);
        assertEquals("UNKNOWN", analytics.getSalesTrendsDaily().get(0).item);
    }

    private static final Schema LEAD = SchemaBuilder.record("Lead").fields()
            .optionalString("itemId").optionalString("orderId").optionalString("item")
            .optionalLong("placedAt").optionalLong("fulfilledAt").optionalLong("leadTimeSeconds")
            .optionalString("assemblyLine").endRecord();

    private static GenericRecord lead(String itemId) {
        GenericRecord r = new GenericData.Record(LEAD);
        r.put("itemId", itemId);
        r.put("orderId", "o1");
        r.put("item", "QDC_A101");
        r.put("placedAt", 1000L);
        r.put("fulfilledAt", 61000L);
        r.put("leadTimeSeconds", 60L);
        r.put("assemblyLine", "QDCA10");
        return r;
    }

    @Test
    void leadTimes() {
        service.onQdca10LeadTime(null);
        service.onQdca10proLeadTime(null);
        service.onQdca10LeadTime(lead("i1"));
        service.onQdca10proLeadTime(lead("i2"));
        assertEquals(60, analytics.getQdca10LeadTimes().get(0).leadTimeSeconds);
        assertEquals(1, analytics.getQdca10proLeadTimes().size());
    }

    @Test
    void leadTimeBrokenRecordBecomesUnknown() {
        service.onQdca10LeadTime(lead(null));
        assertEquals("UNKNOWN", analytics.getQdca10LeadTimes().get(0).itemId);
        service.onQdca10proLeadTime(lead(null));
        assertEquals("UNKNOWN", analytics.getQdca10proLeadTimes().get(0).itemId);
    }

    private static final Schema TURNOVER = SchemaBuilder.record("Turnover").fields()
            .optionalString("item").optionalLong("windowStart").optionalLong("windowEnd")
            .optionalLong("restockRequestedCount").optionalLong("stockoutCancelledCount").endRecord();

    @Test
    void inventoryTurnover() {
        service.onInventoryTurnover(null);
        GenericRecord r = new GenericData.Record(TURNOVER);
        r.put("item", "QDC_A101");
        r.put("windowStart", 1000L);
        r.put("windowEnd", 2000L);
        r.put("restockRequestedCount", 4L);
        r.put("stockoutCancelledCount", 1L);
        service.onInventoryTurnover(r);
        service.onInventoryTurnover(r);
        assertEquals(8, analytics.getInventoryTurnover().get(0).restockRequestedCount);
        // item が、無いレコードは、警告を残して、読み飛ばす
        service.onInventoryTurnover(new GenericData.Record(TURNOVER));
        assertEquals(1, analytics.getInventoryTurnover().size());
    }

    private static final Schema C360 = SchemaBuilder.record("C360").fields()
            .optionalString("customerName").optionalString("loyaltyMemberId").optionalString("lastLocation")
            .optionalString("lastOrderId").optionalLong("lastOrderAt").optionalLong("totalOrders")
            .optionalLong("updatedAt").endRecord();

    @Test
    void customer360() {
        service.onCustomer360(null);
        service.onCustomer360(new GenericData.Record(C360));   // customerName が無い → 読み飛ばす
        GenericRecord r = new GenericData.Record(C360);
        r.put("customerName", "Taro Yamada");
        r.put("loyaltyMemberId", "m-1");
        r.put("lastLocation", "TOKYO");
        r.put("lastOrderId", "o-1");
        r.put("lastOrderAt", 5L);
        r.put("totalOrders", 2L);
        service.onCustomer360(r);
        assertEquals(1, analytics.getCustomer360().size());
        assertEquals(2, analytics.getCustomer360().get(0).totalOrders);
        assertEquals(0, analytics.getCustomer360().get(0).updatedAt);
    }

    @Test
    void deliveryPerformanceKeepsLatestPerLine() {
        Schema schema = SchemaBuilder.record("Delivery").fields().optionalString("lineItemId").optionalString("orderId")
                .optionalString("item").optionalString("deliveryOption").optionalLong("promisedDueAt").optionalLong("completedAt")
                .optionalLong("delaySeconds").optionalString("processSeconds").optionalLong("attempts")
                .optionalBoolean("simulated").endRecord();
        service.onDeliveryPerformance(null);
        service.onDeliveryPerformance(new GenericData.Record(schema));   // lineItemId が無い → 読み飛ばす
        for (long[] v : new long[][] {{10, 5}, {20, -3}}) {
            GenericRecord r = new GenericData.Record(schema);
            r.put("lineItemId", "l-1");
            r.put("orderId", "o-1");
            r.put("completedAt", v[0]);
            r.put("delaySeconds", v[1]);
            service.onDeliveryPerformance(r);
        }
        assertEquals(1, analytics.getDeliveryPerformance().size());
        assertEquals(-3, analytics.getDeliveryPerformance().get(0).delaySeconds);
    }

    private static final Schema RISK = SchemaBuilder.record("Risk").fields()
            .optionalString("item").optionalBoolean("atRisk").optionalLong("lastStockoutEventAt").endRecord();

    @Test
    void stockoutRisk() {
        service.onStockoutRisk(null);
        GenericRecord r = new GenericData.Record(RISK);
        r.put("item", "QDC_A101");
        r.put("atRisk", true);
        r.put("lastStockoutEventAt", 9L);
        service.onStockoutRisk(r);
        assertTrue(analytics.getStockoutRisk().get(0).atRisk);
        service.onStockoutRisk(new GenericData.Record(RISK));
        assertEquals(1, analytics.getStockoutRisk().size());
    }
}
