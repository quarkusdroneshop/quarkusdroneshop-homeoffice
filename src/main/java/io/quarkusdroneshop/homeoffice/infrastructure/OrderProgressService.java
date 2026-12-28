package io.quarkusdroneshop.homeoffice.infrastructure;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import io.quarkusdroneshop.homeoffice.viewmodels.OrderProgress;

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
            return size() > MAX_ORDERS;
        }
    };

    @Incoming("order-tracking")
    public void onTracking(GenericRecord record) {
        if (record != null) {
            advance(text(record, "orderId"), trackingStage(text(record, "stage")));
        }
    }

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
                .map(e -> new OrderProgress(e.getKey(), ORDER.get(e.getValue())))
                .toList();
    }

    private static String text(GenericRecord record, String field) {
        Object value = record.getSchema().getField(field) == null ? null : record.get(field);
        return value == null ? "" : value.toString();
    }
}
