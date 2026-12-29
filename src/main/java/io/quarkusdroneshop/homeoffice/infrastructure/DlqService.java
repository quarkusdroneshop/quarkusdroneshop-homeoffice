package io.quarkusdroneshop.homeoffice.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import io.smallrye.reactive.messaging.annotations.Blocking;
import io.smallrye.reactive.messaging.kafka.Record;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.panache.common.Parameters;
import io.quarkus.scheduler.Scheduled;
import io.quarkusdroneshop.homeoffice.domain.Order;
import io.quarkusdroneshop.homeoffice.viewmodels.FailedOrder;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * 実際の Kafka DLQ トピック (homeoffice-orders-dlq) を使う要対応注文の管理。
 *
 * - 書き込み: 30 分以上完了しない注文を検知して DLQ トピックへ publish (orderId をキー)。
 *   Retry 実行時は status=RETRIED のレコードを追記する (retries をインクリメント)。
 *   注文が完了した場合は status=RESOLVED を追記する。
 * - 読み取り: トピックを先頭から読み、orderId ごとの最新レコードのうち status=FAILED のものが
 *   「現在 DLQ にある注文」。Support 画面 (failedOrders クエリ) はこれを返す。
 */
@ApplicationScoped
public class DlqService {

    @Inject
    AnalyticsService analyticsService;

    @Inject
    @Channel("resubmit-request")
    Emitter<Record<String, String>> resubmitRequests;

    private static final Logger LOGGER = LoggerFactory.getLogger(DlqService.class);
    public static final String DLQ_TOPIC = System.getenv().getOrDefault("DLQ_TOPIC", "homeoffice-orders-dlq");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private KafkaProducer<String, String> producer;

    private static String bootstrap() {
        return System.getenv().getOrDefault("KAFKA_BOOTSTRAP_URLS", "localhost:9092");
    }

    private synchronized KafkaProducer<String, String> producer() {
        if (producer == null) {
            Properties p = new Properties();
            p.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap());
            p.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
            p.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
            p.put(ProducerConfig.ACKS_CONFIG, "all");
            p.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, "5000");
            producer = new KafkaProducer<>(p);
        }
        return producer;
    }

    @PreDestroy
    void close() {
        if (producer != null) {
            producer.close(Duration.ofSeconds(2));
        }
    }

    /** DLQ レコード (orderId ごとの最新状態)。 */
    public static class Entry {
        public String orderId, name, item, reason, status, failedAt;
        /** 最後に操作した時刻と、その結果 */
        public String updatedAt, note;
        public int retries;
    }

    /** 失敗扱い (対応待ち) か破棄した注文。注文ボードの「進行中」には出さない。 */
    private final Set<String> outOfProgress = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public boolean isOutOfProgress(String orderId) {
        return outOfProgress.contains(orderId);
    }

    /** DLQ の記録の状態を覚える。再投入した (RETRIED) ものと、解決したものは、進行中に戻す。 */
    void remember(Entry e) {
        if ("FAILED".equals(e.status) || "DISCARDED".equals(e.status)) {
            outOfProgress.add(e.orderId);
        } else {
            outOfProgress.remove(e.orderId);
        }
    }

    public boolean publish(Entry e) {
        try {
            producer().send(new ProducerRecord<>(DLQ_TOPIC, e.orderId, MAPPER.writeValueAsString(e)));
            producer().flush();
            remember(e);
            return true;
        } catch (Exception ex) {
            LOGGER.error("DLQ publish failed for orderId={}", e.orderId, ex);
            return false;
        }
    }

    /** 30 分以上未完了の注文を、DLQ に (再び) 載せるか。破棄したものは載せず、再投入した直後は待つ。 */
    static boolean shouldQueue(Entry current, Instant threshold) {
        if (current == null || "RESOLVED".equals(current.status)) {
            return true;
        }
        return "RETRIED".equals(current.status)
                && (current.updatedAt == null || Instant.parse(current.updatedAt).isBefore(threshold));
    }

    /** 明細がすべて納期遵守のデータ (完了の記録) にあれば、製造済み。データがなければ判断しない。 */
    static String verdict(Set<String> lineItemIds, Set<String> completedIds) {
        if (lineItemIds.isEmpty() || completedIds.isEmpty()) {
            return "UNKNOWN";
        }
        return completedIds.containsAll(lineItemIds) ? "COMPLETED" : "INCOMPLETE";
    }

    /** 画面からの破棄。記録は残し、一覧から外す。戻り値は破棄した件数。 */
    public int discard(List<String> orderIds) {
        return act(orderIds, e -> {
            e.status = "DISCARDED";
            e.note = "画面から破棄";
            return true;
        });
    }

    /** 画面からの再投入。counter に依頼を送る。戻り値は依頼した件数。 */
    public int resubmit(List<String> orderIds) {
        return act(orderIds, e -> {
            String payload;
            try {
                payload = MAPPER.writeValueAsString(
                        Map.of("requestId", UUID.randomUUID().toString(), "orderId", e.orderId));
                resubmitRequests.send(Record.of(e.orderId, payload)).toCompletableFuture().get(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return false;
            } catch (Exception ex) {
                LOGGER.warn("Resubmit request failed for orderId={}", e.orderId, ex);
                return false;
            }
            e.status = "RETRIED";
            e.retries++;
            e.note = "再投入を依頼しました (counter の返事を待っています)";
            return true;
        });
    }

    private int act(List<String> orderIds, Predicate<Entry> action) {
        if (orderIds == null || orderIds.isEmpty()) {
            return 0;
        }
        Map<String, Entry> latest = readLatest();
        int done = 0;
        for (String orderId : orderIds) {
            Entry e = latest.get(orderId);
            // 対応待ちのものだけを操作する (二重の依頼を防ぐ)
            if (e == null || !"FAILED".equals(e.status) || !action.test(e)) {
                continue;
            }
            e.updatedAt = Instant.now().toString();
            if (publish(e)) {
                done++;
            }
        }
        return done;
    }

    /** counter からの再投入の結果 (orders-resubmit-reply)。 */
    @Incoming("resubmit-reply")
    @Blocking
    @Transactional
    public void onResubmitReply(String payload) {
        String orderId;
        String result;
        try {
            JsonNode reply = MAPPER.readTree(payload);
            orderId = reply.path("orderId").asText("");
            result = reply.path("result").asText("");
        } catch (Exception ex) {
            LOGGER.warn("Resubmit reply parse failed: {}", ex.toString());
            return;
        }
        Entry e = readLatest().get(orderId);
        if (e == null || !"RETRIED".equals(e.status)) {
            return;
        }
        switch (result) {
            case "RESENT" -> e.note = "counter が製造の依頼を送り直しました";
            case "COMPLETED" -> {
                // counter では完成している。本社の記録を完了にして、一覧から外す
                Order order = Order.find("orderId", orderId).firstResult();
                if (order != null && order.orderCompletedTimestamp == null) {
                    order.orderCompletedTimestamp = Instant.now();
                }
                e.status = "RESOLVED";
                e.note = "counter では完成していました";
            }
            case "CANCELLED" -> {
                e.status = "DISCARDED";
                e.note = "counter ではキャンセル済みでした";
            }
            default -> {
                e.status = "FAILED";
                e.note = "counter に注文の記録がなく、送り直せません";
            }
        }
        e.updatedAt = Instant.now().toString();
        publish(e);
    }

    /** DLQ トピックを先頭から読み、orderId ごとの最新レコードを返す。 */
    public Map<String, Entry> readLatest() {
        Map<String, Entry> latest = new LinkedHashMap<>();
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap());
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        p.put(ConsumerConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, "8000");
        p.put(ConsumerConfig.REQUEST_TIMEOUT_MS_CONFIG, "8000");
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
            List<PartitionInfo> infos = c.partitionsFor(DLQ_TOPIC, Duration.ofSeconds(5));
            if (infos == null || infos.isEmpty()) {
                return latest;   // トピック未作成 = DLQ は空
            }
            List<TopicPartition> tps = new ArrayList<>();
            infos.forEach(i -> tps.add(new TopicPartition(i.topic(), i.partition())));
            c.assign(tps);
            c.seekToBeginning(tps);
            Map<TopicPartition, Long> ends = c.endOffsets(tps);
            long deadline = System.currentTimeMillis() + 8000;
            while (System.currentTimeMillis() < deadline) {
                boolean done = tps.stream().allMatch(tp -> c.position(tp) >= ends.getOrDefault(tp, 0L));
                if (done) {
                    break;
                }
                for (ConsumerRecord<String, String> r : c.poll(Duration.ofMillis(500))) {
                    if (r.key() == null || r.value() == null) {
                        continue;
                    }
                    try {
                        latest.put(r.key(), MAPPER.readValue(r.value(), Entry.class));
                    } catch (Exception ex) {
                        LOGGER.warn("DLQ record parse failed key={}", r.key());
                    }
                }
            }
        } catch (Exception ex) {
            LOGGER.warn("DLQ read failed: {}", ex.toString());
        }
        return latest;
    }

    @Transactional
    public List<FailedOrder> failedOrders() {
        Set<String> completed = completedLineItemIds();
        List<FailedOrder> out = new ArrayList<>();
        readLatest().values().stream()
            .filter(e -> "FAILED".equals(e.status) || "RETRIED".equals(e.status))
            .sorted(Comparator.comparing(e -> e.failedAt == null ? "" : e.failedAt))
            .forEach(e -> {
                FailedOrder failed =
                        new FailedOrder(e.orderId, e.name, e.item, e.reason, e.failedAt, e.retries);
                Order order = Order.find("orderId", e.orderId).firstResult();
                Set<String> lineItemIds = new HashSet<>();
                if (order != null && order.getLineItems() != null) {
                    order.getLineItems().forEach(li -> lineItemIds.add(String.valueOf(li.id)));
                }
                failed.verdict = verdict(lineItemIds, completed);
                failed.status = e.status;
                failed.note = e.note;
                out.add(failed);
            });
        return out;
    }

    private Set<String> completedLineItemIds() {
        Set<String> ids = new HashSet<>();
        try {
            analyticsService.getDeliveryPerformance().forEach(d -> ids.add(d.lineItemId));
        } catch (RuntimeException ex) {
            LOGGER.debug("Delivery performance not available: {}", ex.toString());
        }
        return ids;
    }

    /**
     * 30 秒ごとに滞留注文 (30 分以上未完了) を DLQ へ送り、完了済み注文の DLQ 記録を RESOLVED にする。
     */
    @Scheduled(every = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Transactional
    void sync() {
        try {
            Map<String, Entry> latest = readLatest();
            // 再起動の直後も、前の記録を反映する
            latest.values().forEach(this::remember);
            Instant threshold = Instant.now().minus(30, ChronoUnit.MINUTES);

            List<Order> stuck = Order.find(
                "orderPlacedTimestamp < :t AND orderCompletedTimestamp IS NULL",
                Parameters.with("t", threshold)).list();
            Set<String> stuckIds = new HashSet<>();
            for (Order o : stuck) {
                stuckIds.add(o.getOrderId());
                Entry cur = latest.get(o.getOrderId());
                // 対応待ち、破棄済み、再投入した直後のものは、そのままにする
                if (!shouldQueue(cur, threshold)) {
                    continue;
                }
                Entry e = new Entry();
                e.orderId = o.getOrderId();
                e.name = (o.getCustomerLoyaltyId() != null && !o.getCustomerLoyaltyId().isBlank())
                    ? o.getCustomerLoyaltyId()
                    : o.getOrderId().substring(Math.max(0, o.getOrderId().length() - 8));
                e.item = (o.getLineItems() != null && !o.getLineItems().isEmpty())
                    ? o.getLineItems().iterator().next().getItem().name() : "UNKNOWN";
                String by = (o.getLineItems() != null && !o.getLineItems().isEmpty())
                    ? o.getLineItems().iterator().next().getPreparedBy() : null;
                e.reason = (by != null && !by.isBlank()) ? "PROCESSING_TIMEOUT" : "QUEUE_TIMEOUT";
                e.status = "FAILED";
                e.failedAt = o.getOrderPlacedTimestamp() != null
                    ? o.getOrderPlacedTimestamp().toString() : Instant.now().toString();
                e.retries = cur != null ? cur.retries : 0;
                e.note = cur != null ? "再投入しましたが、完了していません" : null;
                publish(e);
            }

            // DLQ 上は FAILED だが、実際には注文が完了した/存在しない → RESOLVED
            for (Entry cur : latest.values()) {
                boolean open = "FAILED".equals(cur.status) || "RETRIED".equals(cur.status);
                if (!open || stuckIds.contains(cur.orderId)) {
                    continue;
                }
                cur.status = "RESOLVED";
                publish(cur);
            }
        } catch (Exception ex) {
            LOGGER.warn("DLQ sync failed: {}", ex.toString());
        }
    }
}
