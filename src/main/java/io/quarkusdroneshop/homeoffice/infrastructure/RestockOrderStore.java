package io.quarkusdroneshop.homeoffice.infrastructure;

import io.quarkusdroneshop.homeoffice.viewmodels.RestockOrder;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 補充の依頼の状況。起動のたびに応答のトピックを先頭から読み直すので、保存しない。 */
@ApplicationScoped
public class RestockOrderStore {

    private static final int SHOWN = 30;

    private final Map<String, RestockOrder> orders = new ConcurrentHashMap<>();

    @Incoming("restock-response")
    @Blocking
    public void onResponse(final GenericRecord record) {
        if (record == null) {
            return;
        }
        Object note = record.get("note");
        Object decidedAt = record.get("decidedAt");
        put(new RestockOrder(record.get("requestId").toString(), record.get("kind").toString(),
                record.get("itemId").toString(), (Integer) record.get("quantity"),
                note == null ? null : note.toString(), record.get("state").toString(),
                time(record.get("requestedAt")), decidedAt == null ? null : time(decidedAt)));
    }

    /** 承認か却下の後に、古い「承認待ち」が届いても戻さない。 */
    public void put(RestockOrder order) {
        orders.merge(order.requestId, order,
                (old, next) -> !"PENDING".equals(old.state) && "PENDING".equals(next.state) ? old : next);
    }

    public List<RestockOrder> recent() {
        return orders.values().stream()
                .sorted(Comparator.comparing((RestockOrder o) -> o.requestedAt).reversed())
                .limit(SHOWN)
                .toList();
    }

    private static String time(Object value) {
        return (value instanceof Instant instant ? instant : Instant.ofEpochMilli((Long) value)).toString();
    }
}
