package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.junit.jupiter.api.Test;

import io.smallrye.reactive.messaging.kafka.Record;

class DlqActionsTest {

    /** Kafka の代わりに、記録を手元に持つ */
    private static final class InMemoryDlq extends DlqService {
        final Map<String, Entry> entries = new LinkedHashMap<>();

        InMemoryDlq(String... statuses) {
            for (int i = 0; i < statuses.length; i++) {
                Entry e = new Entry();
                e.orderId = "o" + i;
                e.status = statuses[i];
                entries.put(e.orderId, e);
            }
        }

        @Override
        public Map<String, Entry> readLatest() {
            return entries;
        }

        @Override
        public boolean publish(Entry e) {
            return true;
        }
    }

    @Test
    void discardsOnlyWaitingOrders() {
        InMemoryDlq dlq = new InMemoryDlq("FAILED", "RESOLVED");
        assertEquals(1, dlq.discard(List.of("o0", "o1", "none")));
        assertEquals("DISCARDED", dlq.entries.get("o0").status);
        assertEquals(0, dlq.discard(null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void resubmitsOnceAndAppliesTheReply() {
        InMemoryDlq dlq = new InMemoryDlq("FAILED", "FAILED", "FAILED");
        dlq.resubmitRequests = mock(Emitter.class);
        when(dlq.resubmitRequests.send(any(Record.class))).thenReturn(CompletableFuture.completedFuture(null));
        assertEquals(3, dlq.resubmit(List.of("o0", "o1", "o2")));
        assertEquals(0, dlq.resubmit(List.of("o0")));

        dlq.onResubmitReply("{\"orderId\":\"o0\",\"result\":\"RESENT\"}");
        dlq.onResubmitReply("{\"orderId\":\"o1\",\"result\":\"CANCELLED\"}");
        dlq.onResubmitReply("{\"orderId\":\"o2\",\"result\":\"NOT_FOUND\"}");
        dlq.onResubmitReply("not json");
        dlq.onResubmitReply("{\"orderId\":\"none\"}");

        assertEquals("RETRIED", dlq.entries.get("o0").status);
        assertEquals("DISCARDED", dlq.entries.get("o1").status);
        assertEquals("FAILED", dlq.entries.get("o2").status);
    }
}
