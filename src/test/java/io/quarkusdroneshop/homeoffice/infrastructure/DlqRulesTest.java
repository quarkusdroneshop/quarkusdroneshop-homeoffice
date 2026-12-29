package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Set;

import org.junit.jupiter.api.Test;

class DlqRulesTest {

    private static DlqService.Entry entry(String status, String updatedAt) {
        DlqService.Entry e = new DlqService.Entry();
        e.status = status;
        e.updatedAt = updatedAt;
        return e;
    }

    @Test
    void discardedAndJustResubmittedOrdersAreNotQueuedAgain() {
        Instant threshold = Instant.parse("2026-12-28T00:00:00Z");
        assertTrue(DlqService.shouldQueue(null, threshold));
        assertTrue(DlqService.shouldQueue(entry("RESOLVED", null), threshold));
        assertFalse(DlqService.shouldQueue(entry("FAILED", null), threshold));
        assertFalse(DlqService.shouldQueue(entry("DISCARDED", null), threshold));
        assertFalse(DlqService.shouldQueue(entry("RETRIED", "2026-12-28T00:10:00Z"), threshold));
        assertTrue(DlqService.shouldQueue(entry("RETRIED", "2026-12-27T23:00:00Z"), threshold));
    }

    @Test
    void verdictNeedsEveryLineInTheCompletionRecords() {
        assertEquals("COMPLETED", DlqService.verdict(Set.of("1"), Set.of("1", "2")));
        assertEquals("INCOMPLETE", DlqService.verdict(Set.of("1", "3"), Set.of("1")));
        assertEquals("UNKNOWN", DlqService.verdict(Set.of("1"), Set.of()));
        assertEquals("UNKNOWN", DlqService.verdict(Set.of(), Set.of("1")));
    }

    @org.junit.jupiter.api.Test
    void failedAndDiscardedOrdersLeaveTheBoardUntilRetried() {
        DlqService service = new DlqService();
        DlqService.Entry e = new DlqService.Entry();
        e.orderId = "o1";
        for (String status : new String[] {"FAILED", "DISCARDED"}) {
            e.status = status;
            service.remember(e);
            org.junit.jupiter.api.Assertions.assertTrue(service.isOutOfProgress("o1"), status);
        }
        for (String status : new String[] {"RETRIED", "RESOLVED"}) {
            e.status = status;
            service.remember(e);
            org.junit.jupiter.api.Assertions.assertFalse(service.isOutOfProgress("o1"), status);
        }
    }
}
