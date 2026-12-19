package io.quarkusdroneshop.homeoffice.infrastructure;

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
        public int retries;
    }

    public void publish(Entry e) {
        try {
            producer().send(new ProducerRecord<>(DLQ_TOPIC, e.orderId, MAPPER.writeValueAsString(e)));
            producer().flush();
        } catch (Exception ex) {
            LOGGER.error("DLQ publish failed for orderId={}", e.orderId, ex);
        }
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

    public List<FailedOrder> failedOrders() {
        List<FailedOrder> out = new ArrayList<>();
        readLatest().values().stream()
            .filter(e -> "FAILED".equals(e.status))
            .sorted(Comparator.comparing(e -> e.failedAt == null ? "" : e.failedAt))
            .forEach(e -> out.add(new FailedOrder(e.orderId, e.name, e.item, e.reason, e.failedAt, e.retries)));
        return out;
    }

    /** Retry を DLQ に記録する (DLQ 一覧から外れる)。 */
    public void markRetried(String orderId) {
        Entry prev = readLatest().get(orderId);
        Entry e = prev != null ? prev : new Entry();
        e.orderId = orderId;
        e.status = "RETRIED";
        e.retries = (prev != null ? prev.retries : 0) + 1;
        publish(e);
    }

    /**
     * 30 秒ごとに滞留注文 (30 分以上未完了) を DLQ へ送り、完了済み注文の DLQ 記録を RESOLVED にする。
     */
    @Scheduled(every = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Transactional
    void sync() {
        try {
            Map<String, Entry> latest = readLatest();
            Instant threshold = Instant.now().minus(30, ChronoUnit.MINUTES);

            List<Order> stuck = Order.find(
                "orderPlacedTimestamp < :t AND orderCompletedTimestamp IS NULL",
                Parameters.with("t", threshold)).list();
            Set<String> stuckIds = new HashSet<>();
            for (Order o : stuck) {
                stuckIds.add(o.getOrderId());
                Entry cur = latest.get(o.getOrderId());
                // 既に FAILED で登録済み、または Retry 後にまだ猶予内 (placedTimestamp が更新される) は何もしない
                if (cur != null && "FAILED".equals(cur.status)) {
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
                publish(e);
            }

            // DLQ 上は FAILED だが、実際には注文が完了した/存在しない → RESOLVED
            for (Entry cur : latest.values()) {
                if (!"FAILED".equals(cur.status) || stuckIds.contains(cur.orderId)) {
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
