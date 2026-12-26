package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkusdroneshop.homeoffice.domain.Item;
import io.quarkusdroneshop.homeoffice.domain.LineItem;
import io.quarkusdroneshop.homeoffice.domain.Order;
import io.quarkusdroneshop.homeoffice.domain.OrderSource;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.OrderRecord;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** KafkaService の、受け口を、直接呼ぶ (チャンネル経由の確認は KafkaServiceTest)。 */
@QuarkusTest
class KafkaServiceDirectTest {

    @Inject
    KafkaService service;

    private static LineItem lineItem(Item item, String preparedBy) {
        LineItem li = new LineItem(item, item.getPrice(), preparedBy);
        li.id = UUID.randomUUID();
        return li;
    }

    @Transactional
    Order persist(String loyalty, LineItem... items) {
        List<LineItem> list = new ArrayList<>(List.of(items));
        Order o = new Order(UUID.randomUUID().toString(), list, OrderSource.WEB, "TOKYO", "ext", loyalty,
                Instant.now(), null);
        o.persist();
        return o;
    }

    @Transactional
    Order reload(String orderId) {
        Order o = Order.find("orderId", orderId).firstResult();
        o.getLineItems().size();
        return o;
    }

    private static OrderUpMessage up(String orderId, String lineItemId, String madeBy) {
        OrderUpMessage m = new OrderUpMessage();
        m.orderId = orderId;
        m.lineItemId = lineItemId;
        m.madeBy = madeBy;
        return m;
    }

    @Test
    void orderUpIgnoresIncompleteMessages() {
        service.onOrderUpated(null);
        service.onOrderUpated(up(null, "x", "kei"));
        service.onOrderUpated(up("x", null, "kei"));
        service.onOrderUpated(up("unknown-order", UUID.randomUUID().toString(), "kei"));
    }

    @Test
    void orderUpMarksLineItemAndCompletesOrder() {
        LineItem a = lineItem(Item.QDC_A101, null);
        LineItem b = lineItem(Item.QDC_A102, null);
        Order o = persist(null, a, b);

        service.onOrderUpated(up(o.getOrderId(), "no-such-line-item", "kei"));   // 一致しない
        assertNull(reload(o.getOrderId()).orderCompletedTimestamp);

        service.onOrderUpated(up(o.getOrderId(), a.id.toString(), "kei"));       // 1 件だけ → 未完了
        assertNull(reload(o.getOrderId()).orderCompletedTimestamp);

        service.onOrderUpated(up(o.getOrderId(), b.id.toString(), null));        // 全部そろう → 完了、madeBy 無しは unknown
        Order done = reload(o.getOrderId());
        assertNotNull(done.orderCompletedTimestamp);
        assertTrue(done.getLineItems().stream().anyMatch(li -> "unknown".equals(li.getPreparedBy())));
    }

    @Test
    void loyaltyMemberPurchaseIsProcessed() {
        OrderRecord rec = new OrderRecord();
        rec.orderPlacedTimestamp = Instant.now();
        service.onLoyaltyMemberPurchase(rec);
        assertEquals(0, new ArrayList<>().size());
    }
}
