package io.quarkusdroneshop.homeoffice.infrastructure;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.quarkusdroneshop.homeoffice.viewmodels.PodStatus;
import io.quarkusdroneshop.homeoffice.viewmodels.PodStatusInput;
import io.vertx.core.json.JsonObject;

/**
 * 各クラスタの Kubernetes API を読んで、Pod の状態を返す。
 * 接続先は環境変数 K8S_API_URL_A/B/C、K8S_TOKEN_A/B/C、K8S_CA_A/B/C (CA は任意)。
 * トークンには、Pod と使用量を読む権限だけを与える。
 */
@GraphQLApi
public class PodStatusResource {

    private static final Logger LOGGER = LoggerFactory.getLogger(PodStatusResource.class);
    /** K8S_NAMESPACE_A/B/C が無いときの Namespace。1 クラスタ構成では、サイトごとに違うので環境変数で渡される */
    private static final String NAMESPACE = "quarkusdroneshop-demo";

    /** 1 回の問い合わせで読んだ、クラスタ 1 つ分 */
    private record Cluster(JsonObject pods, JsonObject metrics, String error) {}

    @Query
    public List<PodStatus> podStatuses(List<PodStatusInput> inputs) {
        Map<String, Cluster> clusters = new HashMap<>();
        List<PodStatus> results = new ArrayList<>();
        for (PodStatusInput input : inputs == null ? List.<PodStatusInput>of() : inputs) {
            // 名前とクラスタは決まった値だけ受け付ける (呼び出し側が接続先を指定できないようにする)
            if (input.name == null || !PodStatusParser.DEPLOYMENTS.containsKey(input.name)
                    || input.cluster == null || !input.cluster.matches("[abcf]-cluster")) {
                continue;
            }
            Cluster cluster = clusters.computeIfAbsent(input.cluster, this::read);
            results.add(cluster.error() != null
                    ? new PodStatus(input.name, "UNKNOWN", cluster.error())
                    : PodStatusParser.parse(input.name, cluster.pods(), cluster.metrics()));
        }
        return results;
    }

    private Cluster read(String clusterName) {
        String suffix = clusterName.substring(0, 1).toUpperCase();
        // 工場クラスタ (F) ができるまでは、模擬工場を B で動かしているので B を読む
        if ("F".equals(suffix) && config("K8S_API_URL_F").isEmpty()) {
            suffix = "B";
        }
        Optional<String> url = config("K8S_API_URL_" + suffix);
        Optional<String> token = config("K8S_TOKEN_" + suffix);
        if (url.isEmpty() || token.isEmpty()) {
            return new Cluster(null, null, "接続先が設定されていません");
        }
        String namespace = config("K8S_NAMESPACE_" + suffix).orElse(NAMESPACE);
        try (HttpClient http = client(config("K8S_CA_" + suffix))) {
            JsonObject pods = get(http, url.get() + "/api/v1/namespaces/" + namespace + "/pods", token.get());
            JsonObject metrics = null;
            try {
                metrics = get(http, url.get() + "/apis/metrics.k8s.io/v1beta1/namespaces/" + namespace + "/pods",
                        token.get());
            } catch (IOException e) {
                LOGGER.warn("Pod metrics unavailable for {}: {}", clusterName, e.getMessage());
            }
            return new Cluster(pods, metrics, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Cluster(null, null, "中断しました");
        } catch (Exception e) {
            LOGGER.warn("Pod status unavailable for {}: {}", clusterName, e.getMessage());
            return new Cluster(null, null, "クラスタの API に接続できません");
        }
    }

    private static Optional<String> config(String name) {
        return ConfigProvider.getConfig().getOptionalValue(name, String.class).filter(v -> !v.isBlank());
    }

    private static HttpClient client(Optional<String> ca) throws GeneralSecurityException, IOException {
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if (ca.isPresent()) {
            KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
            store.load(null, null);
            int i = 0;
            for (Certificate cert : CertificateFactory.getInstance("X.509")
                    .generateCertificates(new ByteArrayInputStream(ca.get().getBytes(StandardCharsets.UTF_8)))) {
                store.setCertificateEntry("ca" + i++, cert);
            }
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, factory.getTrustManagers(), null);
            builder.sslContext(context);
        }
        return builder.build();
    }

    private static JsonObject get(HttpClient http, String url, String token)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token.strip())
                .timeout(Duration.ofSeconds(10))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return new JsonObject(response.body());
    }
}
