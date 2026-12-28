package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

class DataResetResourceTest {

    private static JsonObject job(String at, String key) {
        JsonObject status = new JsonObject();
        if (key != null) {
            status.put(key, 1);
        }
        return new JsonObject().put("metadata", new JsonObject().put("creationTimestamp", at)).put("status", status);
    }

    private static String stateOf(JsonObject... jobs) {
        JsonArray items = new JsonArray();
        for (JsonObject job : jobs) {
            items.add(job);
        }
        return DataResetResource.latest(new JsonObject().put("items", items)).state;
    }

    @Test
    void onlyTheExactPassphraseMatches() {
        assertTrue(DataResetResource.matches("correct-horse-battery", "correct-horse-battery"));
        assertFalse(DataResetResource.matches("correct-horse-battery", "correct-horse"));
        assertFalse(DataResetResource.matches("correct-horse-battery", null));
    }

    @Test
    void isUnavailableWithoutSettings() {
        DataResetResource resource = new DataResetResource();
        assertEquals("UNAVAILABLE", resource.resetStatus().state);
        assertEquals("UNAVAILABLE", resource.resetAllData("anything").state);
    }

    @Test
    void reportsTheNewestJob() {
        assertEquals("IDLE", stateOf());
        assertEquals("RUNNING", stateOf(job("2026-12-28T01:00:00Z", "failed"), job("2026-12-28T02:00:00Z", null)));
        assertEquals("SUCCEEDED", stateOf(job("2026-12-28T03:00:00Z", "succeeded"),
                job("2026-12-28T02:00:00Z", "failed")));
        assertEquals("FAILED", stateOf(job("2026-12-28T01:00:00Z", "failed")));
    }

    @Test
    void buildsAJobFromTheCronJob() {
        JsonObject spec = new JsonObject().put("backoffLimit", 0);
        JsonObject cronJob = new JsonObject().put("spec",
                new JsonObject().put("jobTemplate", new JsonObject().put("spec", spec)));
        JsonObject job = DataResetResource.job(cronJob, 5000);
        assertEquals("data-reset-5", job.getJsonObject("metadata").getString("name"));
        assertEquals(spec, job.getJsonObject("spec"));
    }
}
