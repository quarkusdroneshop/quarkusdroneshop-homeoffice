package io.quarkusdroneshop.homeoffice.infrastructure;

import java.util.Map;
import java.util.regex.Pattern;

import io.quarkusdroneshop.homeoffice.viewmodels.PodStatus;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/** Kubernetes API の Pod 一覧と使用量から、サービスごとの状態を組み立てる */
public final class PodStatusParser {

    /** 画面のサービス名と Deployment 名 */
    public static final Map<String, String> DEPLOYMENTS = Map.of(
            "Web", "web",
            "Counter", "counter",
            "QDCA10", "qdca10",
            "QDCA10Pro", "qdca10pro",
            "Inventory", "inventory",
            "ProductionControl", "production-control",
            "Homeoffice", "homeoffice-backend",
            "HomeofficUI", "homeoffice-ui",
            "CustomerUI", "homecustomer-ui",
            "Factory", "factory");

    private PodStatusParser() {}

    public static PodStatus parse(String name, JsonObject pods, JsonObject metrics) {
        // <deployment>-<ReplicaSet のハッシュ>-<5 文字>。ビルドや Job、inventory-candidate の Pod は含めない
        Pattern owned = Pattern.compile(Pattern.quote(DEPLOYMENTS.get(name)) + "-[a-f0-9]{7,10}-[a-z0-9]{5}");
        PodStatus result = new PodStatus(name, "NG", null);
        for (Object o : pods.getJsonArray("items", new JsonArray())) {
            JsonObject pod = (JsonObject) o;
            JsonObject status = pod.getJsonObject("status", new JsonObject());
            String phase = status.getString("phase", "");
            if (!owned.matcher(pod.getJsonObject("metadata").getString("name")).matches()
                    || "Succeeded".equals(phase)
                    // 入れ替えで残った、追い出された Pod は数えない
                    || "Evicted".equals(status.getString("reason"))) {
                continue;
            }
            result.totalPods++;
            JsonArray containers = status.getJsonArray("containerStatuses", new JsonArray());
            boolean ready = "Running".equals(phase) && !containers.isEmpty();
            for (Object c : containers) {
                JsonObject container = (JsonObject) c;
                result.restarts += container.getInteger("restartCount", 0);
                ready &= container.getBoolean("ready", false);
                JsonObject waiting = container.getJsonObject("state", new JsonObject()).getJsonObject("waiting");
                if (waiting != null) {
                    result.detail = waiting.getString("reason");
                }
            }
            if (ready) {
                result.readyPods++;
            }
            String started = status.getString("startTime");
            if (started != null && (result.startedAt == null || started.compareTo(result.startedAt) > 0)) {
                result.startedAt = started;
            }
        }
        if (result.totalPods == 0) {
            result.detail = "Pod がありません";
            return result;
        }
        result.status = result.readyPods == result.totalPods ? "OK" : "NG";

        for (Object o : metrics == null ? new JsonArray() : metrics.getJsonArray("items", new JsonArray())) {
            JsonObject pod = (JsonObject) o;
            if (!owned.matcher(pod.getJsonObject("metadata").getString("name")).matches()) {
                continue;
            }
            for (Object c : pod.getJsonArray("containers", new JsonArray())) {
                JsonObject usage = ((JsonObject) c).getJsonObject("usage", new JsonObject());
                result.cpuMillicores = sum(result.cpuMillicores, quantity(usage.getString("cpu", "0")) * 1000);
                result.memoryBytes = sum(result.memoryBytes, quantity(usage.getString("memory", "0")));
            }
        }
        return result;
    }

    private static Double sum(Double total, double value) {
        return total == null ? value : total + value;
    }

    /** Kubernetes の数量 (250m, 1234567n, 512Mi など) を、基本の単位の数にする */
    static double quantity(String text) {
        String[] suffixes = {"Ki", "Mi", "Gi", "n", "u", "m", "k", "M", "G"};
        double[] factors = {1024, 1048576, 1073741824, 1e-9, 1e-6, 1e-3, 1e3, 1e6, 1e9};
        for (int i = 0; i < suffixes.length; i++) {
            if (text.endsWith(suffixes[i])) {
                return Double.parseDouble(text.substring(0, text.length() - suffixes[i].length())) * factors[i];
            }
        }
        return Double.parseDouble(text);
    }
}
