package io.quarkusdroneshop.homeoffice.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Order と LineItem の equals / hashCode / toString が、相互再帰 (StackOverflowError) や NPE にならないことの検査。 */
class OrderLineItemCycleTest {

    private static Order order(String id, BigDecimal price) {
        List<LineItem> items = new ArrayList<>();
        LineItem li = new LineItem(Item.QDC_A101, price, "kei");
        li.id = UUID.randomUUID();
        items.add(li);
        return new Order(id, items, OrderSource.WEB, "TOKYO", "ext-1", "m-1",
                Instant.parse("2026-01-01T00:00:00Z"), null);
    }

    @Test
    void ordersWithLineItemsCanBeHashedAndCompared() {
        Order a = order("o-1", new BigDecimal("135.50"));
        Order same = order("o-1", new BigDecimal("135.50"));
        assertEquals(a.hashCode(), same.hashCode());
        assertEquals(a, same);
        assertNotEquals(a, order("o-2", new BigDecimal("135.50")));
        assertNotEquals(a, order("o-1", new BigDecimal("1.00")));
    }

    @Test
    void lineItemsCanBeHashedAndCompared() {
        Order o = order("o-1", new BigDecimal("10"));
        LineItem x = o.getLineItems().iterator().next();
        LineItem y = order("o-1", new BigDecimal("10")).getLineItems().iterator().next();
        assertEquals(x, y);
        assertEquals(x.hashCode(), y.hashCode());
        assertNotEquals(x, order("o-9", new BigDecimal("10")).getLineItems().iterator().next());
    }

    @Test
    void orderCanBeUsedInHashSet() {
        Set<Order> set = new HashSet<>();
        set.add(order("o-1", new BigDecimal("10")));
        assertTrue(set.contains(order("o-1", new BigDecimal("10"))));
    }

    @Test
    void toStringWorksWithAndWithoutLineItems() {
        Order withItems = order("o-1", new BigDecimal("10"));
        assertTrue(withItems.toString().contains("o-1"));
        assertTrue(withItems.toString().contains("QDC_A101"));
        Order noList = new Order();
        noList.orderId = "o-2";
        assertNotNull(noList.toString());
        assertTrue(noList.toString().contains("lineItems=null"));
    }
}
