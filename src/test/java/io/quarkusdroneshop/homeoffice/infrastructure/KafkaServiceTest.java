package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;
import io.quarkusdroneshop.homeoffice.infrastructure.domain.OrderRecord;
import io.smallrye.reactive.messaging.memory.TestIncoming;
import io.smallrye.reactive.messaging.memory.TestingConnector;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import org.junit.jupiter.api.Test;

import jakarta.inject.Inject;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@QuarkusTest
@QuarkusTestResource(KafkaTestResource.class)
public class KafkaServiceTest {

    @InjectSpy
    KafkaService kafkaService;

    @InjectSpy
    OrderAssemblyAggregator orderAssemblyAggregator;

    @Inject
    @Connector("smallrye-testing")
    TestingConnector connector;

    private OrderRecord buildOrderRecord() {
        OrderRecord rec = new OrderRecord();
        rec.orderPlacedTimestamp = Instant.now();
        rec.orderCompletedTimestamp = Instant.now();
        return rec;
    }

    @Test
    void testOnLineItem_isCalled() {
        TestIncoming<OrderPlacedLineItem> source = connector.source("orders-created");
        OrderPlacedLineItem event = new OrderPlacedLineItem(
                "order-1", "WEB", "ATLANTA", null,
                "item-1", "QDC_A101", "Taro", java.math.BigDecimal.valueOf(135.50), "QDCA10");
        source.deliver(event);
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(
                () -> verify(orderAssemblyAggregator).onLineItem(any(OrderPlacedLineItem.class)));
    }

    @Test
    void testOnOrderUpdated_isCalled() {
        TestIncoming<OrderUpMessage> source = connector.source("orders-updated");
        OrderUpMessage msg = new OrderUpMessage();
        msg.orderId = "nonexistent-order-id";
        msg.lineItemId = "nonexistent-line-item-id";
        msg.madeBy = "tester";
        source.deliver(msg);
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(
                () -> verify(kafkaService).onOrderUpated(any(OrderUpMessage.class)));
    }

    @Test
    void testOnLoyaltyMemberPurchase_isCalled() {
        TestIncoming<OrderRecord> source = connector.source("loyalty-member-purchase");
        source.deliver(buildOrderRecord());
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(
                () -> verify(kafkaService).onLoyaltyMemberPurchase(any(OrderRecord.class)));
    }
}
