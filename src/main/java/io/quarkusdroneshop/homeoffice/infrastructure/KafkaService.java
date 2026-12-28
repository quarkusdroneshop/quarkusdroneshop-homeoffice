package io.quarkusdroneshop.homeoffice.infrastructure;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import io.quarkus.scheduler.Scheduled;
import io.quarkusdroneshop.homeoffice.domain.LineItem;
import io.quarkusdroneshop.homeoffice.domain.Order;
import io.smallrye.reactive.messaging.annotations.Blocking;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import jakarta.inject.Inject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static io.quarkusdroneshop.homeoffice.infrastructure.KafkaTopics.ORDERS_UPDATED;

@ApplicationScoped
public class KafkaService {

    private static final Logger LOGGER = LoggerFactory.getLogger(KafkaService.class);

    @Inject
    OrderService orderService;

    /** 完了通知より後に注文が保存されるのを待つ時間 */
    private static final long WAIT_FOR_ORDER_MS = 60_000;

    private record Waiting(OrderUpMessage orderUp, long expiresAt) {}

    private final Queue<Waiting> waiting = new ConcurrentLinkedQueue<>();

    // orders-created (dataproduct-order-events) の取り込みは OrderAssemblyAggregator に
    // 移管した。明細単位で届くイベントを orderId ごとに集約してから OrderService.process() を
    // 呼ぶ必要があるため、単純な @Incoming ハンドラでは表現できずクラスを分けている。

    /**
     * qdca10 / qdca10pro が発行する OrderUp（{orderId, lineItemId, item, name, timestamp, madeBy}）
     * を受信し、該当する LineItem の preparedBy を更新する。以前はここを OrderRecord
     * （counter からの新規注文通知と同じ型）で受けていたため、形状が合わず全フィールドが
     * null のまま新しいゴミ注文を作成し続けていた。
     */
    @Scheduled(every = "2s")
    @Transactional
    void applyWaitingOrderUps() {
        // この回に処理する分だけ取り出す (まだ注文が無いものは onOrderUpated が戻す)
        for (int i = waiting.size(); i > 0; i--) {
            Waiting next = waiting.poll();
            if (next == null) {
                return;
            }
            if (Order.count("orderId", next.orderUp().orderId) > 0) {
                onOrderUpated(next.orderUp());
            } else if (System.currentTimeMillis() < next.expiresAt()) {
                waiting.add(next);
            } else {
                LOGGER.warn("OrderUp received for unknown orderId: {}", next.orderUp().orderId);
            }
        }
    }

    @Incoming(ORDERS_UPDATED)
    @Blocking
    @Transactional
    public void onOrderUpated(final OrderUpMessage orderUp) {

        // dataproduct-order-events を共有購読しているため、LINE_ITEM_STATUS_CHANGED 以外
        // (ORDER_PLACED 等) は OrderUpMessageAvroDeserializer が null を返して破棄する。
        // 専用トピック (旧 shop-bsite.orders-up) の頃は全メッセージが必ず OrderUp だったため
        // このチェックが無く、null 混入で NullPointerException によりクラッシュループしていた。
        if (orderUp == null) {
            return;
        }

        LOGGER.debug("OrderUp received: orderId={}, lineItemId={}, madeBy={}",
            orderUp.orderId, orderUp.lineItemId, orderUp.madeBy);

        if (orderUp.orderId == null || orderUp.lineItemId == null) {
            LOGGER.warn("OrderUp message missing orderId/lineItemId, ignoring: {}", orderUp.orderId);
            return;
        }

        try {
            // 過去 (Item enum のリネーム前, 例: QDC_A105_PRO03 -> QDC_A105_Pro03) に保存された
            // 注文は、DB 上の item カラムが現在の enum 定数と一致せず Order.find() の時点で
            // IllegalArgumentException ("No enum constant ...") が飛ぶことがある。1件の不正
            // レコードでチャンネル全体がクラッシュループしないよう、ここで捕捉して読み飛ばす。
            Order order = Order.find("orderId", orderUp.orderId).firstResult();
            if (order == null) {
                // 注文は、明細をまとめてから (数秒後に) 保存する。先に届いた完了通知は、保持して後で反映する
                waiting.add(new Waiting(orderUp, System.currentTimeMillis() + WAIT_FOR_ORDER_MS));
                return;
            }

            List<LineItem> lineItems = order.getLineItems() != null
                ? new ArrayList<>(order.getLineItems())
                : new ArrayList<>();

            boolean matched = false;
            for (LineItem lineItem : lineItems) {
                if (lineItem.id != null && lineItem.id.toString().equals(orderUp.lineItemId)) {
                    lineItem.setPreparedBy(orderUp.madeBy != null ? orderUp.madeBy : "unknown");
                    matched = true;
                    break;
                }
            }

            if (!matched) {
                LOGGER.warn("OrderUp lineItemId {} not found on order {}", orderUp.lineItemId, orderUp.orderId);
                return;
            }

            boolean allPrepared = !lineItems.isEmpty()
                && lineItems.stream().allMatch(li -> li.getPreparedBy() != null && !li.getPreparedBy().isBlank());
            if (allPrepared) {
                order.orderCompletedTimestamp = Instant.now();
            }
            order.persist();
        } catch (Exception e) {
            LOGGER.error("Failed to process OrderUp for orderId={}, skipping", orderUp.orderId, e);
        }
    }

}
