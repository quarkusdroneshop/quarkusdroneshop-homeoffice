package io.quarkusdroneshop.homeoffice.infrastructure;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;

import jakarta.enterprise.context.ApplicationScoped;

import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.reactive.messaging.Message;

import io.quarkusdroneshop.homeoffice.viewmodels.OrderProgress;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;

/**
 * counter の注文の追跡 (dataproduct-order-tracking) と、工場の工程の進捗
 * (dataproduct-process-progress) から、注文ごとの段階を持つ。起動のたびに先頭から読み直す。
 */
@ApplicationScoped
public class OrderProgressService {

    /** 段階は前にだけ進める (後から届いた古い記録で、戻さない)。CANCELLED は最後。 */
    private static final List<String> ORDER =
            List.of("RECEIVED", "TRANSPORT", "PRODUCTION", "SHIPPING", "DONE", "CANCELLED");
    private static final int MAX_ORDERS = 2000;

    private final Map<String, Integer> stages = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            if (size() <= MAX_ORDERS) {
                return false;
            }
            finishedAt.remove(eldest.getKey());
            return true;
        }
    };

    /** 完了の時刻には、Kafka の記録の時刻を使う (起動し直して読み直しても変わらない)。 */
    @Incoming("order-tracking")
    public CompletionStage<Void> onTracking(Message<GenericRecord> message) {
        GenericRecord record = message.getPayload();
        if (record != null) {
            Instant at = message.getMetadata(IncomingKafkaRecordMetadata.class)
                    .map(IncomingKafkaRecordMetadata::getTimestamp)
                    .orElseGet(Instant::now);
            String orderId = text(record, "orderId");
            String stage = trackingStage(text(record, "stage"));
            advance(orderId, stage);
            finish(orderId, stage, at);
        }
        return message.ack();
    }

    private synchronized void finish(String orderId, String stage, Instant at) {
        if ("DONE".equals(stage) || "CANCELLED".equals(stage)) {
            finishedAt.putIfAbsent(orderId, at);
        }
    }

    private final Map<String, Instant> finishedAt = new HashMap<>();

    @Incoming("process-progress")
    public void onProgress(GenericRecord record) {
        if (record != null) {
            advance(text(record, "orderId"), processStage(text(record, "process")));
        }
    }

    static String trackingStage(String stage) {
        return switch (stage) {
            case "RECEIVED", "SCHEDULED" -> "RECEIVED";
            case "IN_PRODUCTION" -> "PRODUCTION";
            case "SHIPPED" -> "SHIPPING";
            case "DELIVERED" -> "DONE";
            case "CANCELLED" -> "CANCELLED";
            default -> null;
        };
    }

    /** 工程の名前: RETRIEVE (出庫) と TRANSPORT (搬送) は移送、PROCESS は製造、SORT (仕分け) は発送。 */
    static String processStage(String process) {
        return switch (process) {
            case "RETRIEVE", "TRANSPORT" -> "TRANSPORT";
            case "PROCESS" -> "PRODUCTION";
            case "SORT" -> "SHIPPING";
            default -> null;
        };
    }

    synchronized void advance(String orderId, String stage) {
        if (orderId.isEmpty() || stage == null) {
            return;
        }
        stages.merge(orderId, ORDER.indexOf(stage), Math::max);
    }

    public synchronized List<OrderProgress> stages() {
        return stages.entrySet().stream()
                .map(e -> new OrderProgress(e.getKey(), ORDER.get(e.getValue()),
                        finishedAt.containsKey(e.getKey()) ? finishedAt.get(e.getKey()).toString() : null))
                .toList();
    }

    private static String text(GenericRecord record, String field) {
        Object value = record.getSchema().getField(field) == null ? null : record.get(field);
        return value == null ? "" : value.toString();
    }
}
