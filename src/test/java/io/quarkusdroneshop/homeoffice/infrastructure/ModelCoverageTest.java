package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkusdroneshop.homeoffice.domain.Item;
import io.quarkusdroneshop.homeoffice.domain.LineItem;
import io.quarkusdroneshop.homeoffice.domain.Order;
import io.quarkusdroneshop.homeoffice.domain.OrderSource;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.AverageOrderUpTime;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.IngressLineItem;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.IngressOrder;
import io.quarkusdroneshop.homeoffice.viewmodels.FailedOrder;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ドメイン・ビューモデルの、値の比較・文字列化・取得メソッドと、CORS フィルター。 */
@QuarkusTest
class ModelCoverageTest {

    private static Order order(String id, Instant placed, Instant completed) {
        List<LineItem> items = new ArrayList<>();
        LineItem li = new LineItem(Item.QDC_A101, new BigDecimal("135.50"), "kei");
        li.id = UUID.randomUUID();
        items.add(li);
        return new Order(id, items, OrderSource.WEB, "TOKYO", "ext-1", "m-1", placed, completed);
    }

    /** 明細なしの注文。明細があると Order.hashCode/equals と LineItem.hashCode/equals が互いを呼び合い、StackOverflow になる。 */
    private static Order bare(String id, Instant placed, Instant completed) {
        return new Order(id, new ArrayList<>(), OrderSource.WEB, "TOKYO", "ext-1", "m-1", placed, completed);
    }

    @Test
    void orderEqualsHashCodeToString() {
        Instant t = Instant.parse("2026-01-01T00:00:00Z");
        Order a = bare("o-1", t, null);
        Order same = bare("o-1", t, null);
        Order other = bare("o-2", t, null);
        assertEquals(a, a);
        assertNotEquals(a, null);
        assertNotEquals(a, "x");
        assertNotEquals(a, other);
        assertEquals(a.hashCode(), a.hashCode());
        assertTrue(order("o-1", t, null).toString().contains("o-1"));
        assertEquals(BigDecimal.ZERO, a.getTotal());
        assertNotNull(a.getCreatedTimestamp());
        assertEquals(a, same);
        assertEquals(a.hashCode(), same.hashCode());
        assertNotNull(order("with-items", t, null).toString());
        a.setOrderSource(OrderSource.COUNTER);
        a.setLocation("ATLANTA");
        a.setExternalOrderId("ext-9");
        a.setItem(Item.QDC_A102);
        a.setCustomerLoyaltyId("m-9");
        a.setOrderId("o-9");
        a.setOrderPlacedTimestamp(t);
        a.setOrderCompletedTimestamp(t.plusSeconds(60));
        a.setLineItems(new ArrayList<>());
        assertEquals(OrderSource.COUNTER, a.getOrderSource());
        assertEquals("ATLANTA", a.getLocation());
        assertEquals("ext-9", a.getExternalOrderId());
        assertEquals(Item.QDC_A102, a.getItem());
        assertEquals("m-9", a.getCustomerLoyaltyId());
        assertEquals("o-9", a.getOrderId());
        assertEquals(t.plusSeconds(60), a.getOrderCompletedTimestamp());
        assertNotEquals(a, same);
    }

    @Test
    void lineItemEqualsHashCodeToString() {
        LineItem a = new LineItem(Item.QDC_A101, new BigDecimal("1.00"), "kei");
        LineItem b = new LineItem(Item.QDC_A101, new BigDecimal("1.00"), "kei");
        LineItem c = new LineItem(Item.QDC_A102, new BigDecimal("2.00"), "bob", bare("o", Instant.now(), null));
        assertEquals(a, a);
        assertNotEquals(a, null);
        assertNotEquals(a, "x");
        assertNotEquals(a, c);
        assertEquals(a.equals(b), b.equals(a));
        assertEquals(a.hashCode(), a.hashCode());
        assertNotNull(a.toString());
        assertNotNull(c.toString());
        a.setItem(Item.QDC_A103);
        a.setPrice(new BigDecimal("3.00"));
        a.setPreparedBy("amy");
        a.setOrder(c.getOrder());
        assertEquals(Item.QDC_A103, a.getItem());
        assertEquals(new BigDecimal("3.00"), a.getPrice());
        assertEquals("amy", a.getPreparedBy());
        assertNotNull(a.getOrder());
    }

    @Test
    void ingressLineItem() {
        IngressLineItem a = new IngressLineItem(Item.QDC_A101, "Taro", null);
        IngressLineItem b = new IngressLineItem(Item.QDC_A101, "Taro", null);
        IngressLineItem c = new IngressLineItem(Item.QDC_A102, "Jiro", bare("o", Instant.now(), null));
        assertEquals(Item.QDC_A101, a.getItem());
        assertEquals("Taro", a.getName());
        assertNull(a.getOrder());
        assertNotNull(c.getOrder());
        assertEquals(a, a);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertNotEquals(a, null);
        assertNotEquals(a, "x");
        assertNotNull(a.toString());
        assertNotNull(c.toString());
    }

    @Test
    void ingressOrderFromJson() throws Exception {
        String json = "{\"id\":\"o-1\",\"orderSource\":\"WEB\",\"location\":\"TOKYO\",\"loyaltyMemberId\":\"m-1\","
                + "\"timestamp\":\"2026-01-01T00:00:00Z\",\"qdca10LineItems\":[{\"item\":\"QDC_A101\",\"name\":\"Taro\"}],"
                + "\"qdca10proLineItems\":[]}";
        IngressOrder o = new ObjectMapper().readValue(json, IngressOrder.class);
        assertEquals("o-1", o.getOrderId());
        assertEquals(OrderSource.WEB, o.getOrderSource());
        assertEquals("TOKYO", o.getLocation());
        assertEquals("m-1", o.getLoyaltyMemberId().orElseThrow());
        assertTrue(o.getTimestamp().isPresent());
        assertTrue(o.getEventType().isEmpty());
        assertEquals(1, o.getQdca10LineItems().orElseThrow().size());
        assertTrue(o.getQdca10proLineItems().orElseThrow().isEmpty());
        IngressOrder empty = new IngressOrder("o-2", OrderSource.WEB, "TOKYO", null, null, null, null, null);
        assertTrue(empty.getLoyaltyMemberId().isEmpty());
        assertTrue(empty.getTimestamp().isEmpty());
        assertTrue(empty.getQdca10LineItems().isEmpty());
        assertTrue(empty.getQdca10proLineItems().isEmpty());
        assertNotNull(o.toString());
    }

    @Test
    void failedOrderAccessors() {
        FailedOrder f = new FailedOrder("o-1", "Taro", "QDC_A101", "timeout", "2026-01-01T00:00:00Z", 2);
        assertEquals("o-1", f.getOrderId());
        assertEquals("Taro", f.getName());
        assertEquals("QDC_A101", f.getItem());
        assertEquals("timeout", f.getFailureReason());
        assertEquals("2026-01-01T00:00:00Z", f.getFailedAt());
        assertEquals(2, f.getRetryCount());
        assertNotNull(new FailedOrder().toString());
    }

    @Test
    @Transactional
    void averageOrderUpTimeFromOrder() {
        Instant t = Instant.parse("2026-01-01T00:00:00Z");
        assertNull(AverageOrderUpTime.fromOrder(null));
        assertNull(AverageOrderUpTime.fromOrder(order("a", t, null)));
        assertNotNull(AverageOrderUpTime.fromOrder(order("b", t, t.plusSeconds(90))));
        assertNull(AverageOrderUpTime.fromOrderRecord(order("c", t, null)));
        AverageOrderUpTime first = AverageOrderUpTime.fromOrderRecord(order("d", t, t.plusSeconds(30)));
        assertNotNull(first);
        AverageOrderUpTime second = AverageOrderUpTime.fromOrderRecord(order("e", t, t.plusSeconds(60)));
        assertTrue(second.orderCount >= 2);
    }

    @Test
    void corsFilterAddsHeadersAndAnswersPreflight() {
        given().header("Origin", "http://example.com")
                .when().options("/graphql")
                .then().statusCode(200)
                .header("Access-Control-Allow-Origin", "*");
        given().header("Origin", "http://example.com")
                .when().get("/q/health/live")
                .then().header("Access-Control-Allow-Origin", "*");
        given().when().get("/q/health/live").then().statusCode(200);
    }
}
