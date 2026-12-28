package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import io.quarkusdroneshop.homeoffice.viewmodels.PodStatus;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

class PodStatusParserTest {

    private static JsonObject pod(String name, String phase, boolean ready, int restarts) {
        return new JsonObject()
                .put("metadata", new JsonObject().put("name", name))
                .put("status", new JsonObject().put("phase", phase).put("startTime", "2026-12-28T00:00:00Z")
                        .put("containerStatuses", new JsonArray().add(
                                new JsonObject().put("ready", ready).put("restartCount", restarts))));
    }

    private static JsonObject items(JsonObject... values) {
        JsonArray array = new JsonArray();
        for (JsonObject value : values) {
            array.add(value);
        }
        return new JsonObject().put("items", array);
    }

    @Test
    void countsOnlyThePodsOfTheDeployment() {
        JsonObject pods = items(
                pod("qdca10-d77b54584-wkss4", "Running", true, 2),
                pod("qdca10pro-78d4754dd-c9ds7", "Running", false, 7),
                pod("qdca10-1-build", "Succeeded", false, 0));
        JsonObject metrics = items(new JsonObject()
                .put("metadata", new JsonObject().put("name", "qdca10-d77b54584-wkss4"))
                .put("containers", new JsonArray().add(new JsonObject()
                        .put("usage", new JsonObject().put("cpu", "2500000n").put("memory", "200Mi")))));

        PodStatus status = PodStatusParser.parse("QDCA10", pods, metrics);

        assertEquals("OK", status.status);
        assertEquals(1, status.totalPods);
        assertEquals(2, status.restarts);
        assertEquals(2.5, status.cpuMillicores, 0.001);
        assertEquals(200 * 1048576.0, status.memoryBytes, 0.001);
    }

    @Test
    void reportsNotReadyAndMissingPodsAsNg() {
        PodStatus notReady = PodStatusParser.parse("Inventory", items(
                pod("inventory-7c789bf7c4-hrg7d", "Running", false, 1),
                pod("inventory-candidate-7c789bf7c4-abcde", "Running", true, 0)), null);
        assertEquals("NG", notReady.status);
        assertEquals(1, notReady.totalPods);
        assertNull(notReady.cpuMillicores);

        assertEquals("NG", PodStatusParser.parse("Web", items(), null).status);
    }
}
