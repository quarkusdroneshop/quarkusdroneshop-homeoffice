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
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Optional;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Mutation;
import org.eclipse.microprofile.graphql.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.vertx.core.json.JsonObject;

/**
 * 画面の「データを消す」。合言葉が一致したときだけ、CronJob data-reset (停止中の雛形) から Job を作る。
 * 消す処理は Job がする。バックエンドが持つのは、その Job を作る権限だけ。
 *
 * 環境変数: RESET_PASSPHRASE、RESET_API_URL、RESET_TOKEN、RESET_CA (Secret homeoffice-data-reset)。
 * 無ければ、この操作は使えない。
 */
@GraphQLApi
public class DataResetResource {

    private static final Logger LOGGER = LoggerFactory.getLogger(DataResetResource.class);
    /** homeoffice (C) の Namespace。1 クラスタ構成では K8S_NAMESPACE_C で渡される */
    private static final String BASE = "/apis/batch/v1/namespaces/" + ConfigProvider.getConfig()
            .getOptionalValue("K8S_NAMESPACE_C", String.class)
            .filter(v -> !v.isBlank()).orElse("quarkusdroneshop-demo");
    private static final String JOBS = BASE + "/jobs";
    private static final String CRONJOB = BASE + "/cronjobs/data-reset";
    private static final long FAILURE_DELAY_MS = 2000;

    public static class ResetStatus {
        /** UNAVAILABLE, IDLE, REJECTED, RUNNING, SUCCEEDED, FAILED */
        public String state;
        public String message;

        public ResetStatus() {
        }

        public ResetStatus(String state, String message) {
            this.state = state;
            this.message = message;
        }
    }

    record Target(String passphrase, String url, String token, String ca) {
    }

    @Query
    public ResetStatus resetStatus() {
        Optional<Target> target = target();
        if (target.isEmpty()) {
            return new ResetStatus("UNAVAILABLE", "初期化は、まだ設定されていません");
        }
        try (HttpClient http = client(target.get().ca())) {
            return latest(send(http, target.get(), JOBS + "?labelSelector=app%3Ddata-reset", null));
        } catch (Exception e) {
            return failed(e);
        }
    }

    /** 同時に 2 本は作らない。 */
    @Mutation
    public synchronized ResetStatus resetAllData(String passphrase) {
        Optional<Target> target = target();
        if (target.isEmpty()) {
            return new ResetStatus("UNAVAILABLE", "初期化は、まだ設定されていません");
        }
        if (!matches(target.get().passphrase(), passphrase)) {
            LOGGER.warn("Data reset rejected: wrong passphrase");
            pause();
            return new ResetStatus("REJECTED", "合言葉が違います");
        }
        try (HttpClient http = client(target.get().ca())) {
            ResetStatus current = latest(send(http, target.get(), JOBS + "?labelSelector=app%3Ddata-reset", null));
            if ("RUNNING".equals(current.state)) {
                return current;
            }
            JsonObject cronJob = send(http, target.get(), CRONJOB, null);
            send(http, target.get(), JOBS, job(cronJob, System.currentTimeMillis()));
            LOGGER.warn("Data reset started");
            return new ResetStatus("RUNNING", "初期化を始めました");
        } catch (Exception e) {
            return failed(e);
        }
    }

    static boolean matches(String expected, String actual) {
        return actual != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    static JsonObject job(JsonObject cronJob, long now) {
        JsonObject template = cronJob.getJsonObject("spec").getJsonObject("jobTemplate");
        return new JsonObject()
                .put("apiVersion", "batch/v1")
                .put("kind", "Job")
                .put("metadata", new JsonObject()
                        .put("name", "data-reset-" + now / 1000)
                        .put("labels", new JsonObject().put("app", "data-reset")))
                .put("spec", template.getJsonObject("spec"));
    }

    static ResetStatus latest(JsonObject jobs) {
        JsonObject last = null;
        for (Object item : jobs.getJsonArray("items")) {
            JsonObject job = (JsonObject) item;
            if (last == null || created(job).compareTo(created(last)) > 0) {
                last = job;
            }
        }
        if (last == null) {
            return new ResetStatus("IDLE", "まだ実行していません");
        }
        JsonObject status = last.getJsonObject("status", new JsonObject());
        String at = created(last);
        if (status.getInteger("succeeded", 0) > 0) {
            return new ResetStatus("SUCCEEDED", "初期化が終わりました (開始 " + at + ")");
        }
        if (status.getInteger("failed", 0) > 0) {
            return new ResetStatus("FAILED", "初期化に失敗しました。Job のログを確認してください (開始 " + at + ")");
        }
        return new ResetStatus("RUNNING", "初期化を実行中です (開始 " + at + ")");
    }

    private static String created(JsonObject job) {
        return job.getJsonObject("metadata").getString("creationTimestamp", "");
    }

    private static ResetStatus failed(Exception e) {
        if (e instanceof InterruptedException) {
            Thread.currentThread().interrupt();
        }
        LOGGER.warn("Data reset request failed: {}", e.getMessage());
        return new ResetStatus("FAILED", "クラスタの API に接続できません");
    }

    private static void pause() {
        try {
            Thread.sleep(FAILURE_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Optional<Target> target() {
        Optional<String> passphrase = config("RESET_PASSPHRASE");
        Optional<String> url = config("RESET_API_URL");
        Optional<String> token = config("RESET_TOKEN");
        Optional<String> ca = config("RESET_CA");
        if (passphrase.isEmpty() || url.isEmpty() || token.isEmpty() || ca.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Target(passphrase.get(), url.get(), token.get().strip(), ca.get()));
    }

    private static Optional<String> config(String name) {
        return ConfigProvider.getConfig().getOptionalValue(name, String.class).filter(v -> !v.isBlank());
    }

    private static HttpClient client(String ca) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        int i = 0;
        for (Certificate cert : CertificateFactory.getInstance("X.509")
                .generateCertificates(new ByteArrayInputStream(ca.getBytes(StandardCharsets.UTF_8)))) {
            store.setCertificateEntry("ca" + i++, cert);
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).sslContext(context).build();
    }

    private static JsonObject send(HttpClient http, Target target, String path, JsonObject body)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(target.url() + path))
                .header("Authorization", "Bearer " + target.token())
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(10));
        if (body != null) {
            request.POST(HttpRequest.BodyPublishers.ofString(body.encode()));
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 300) {
            throw new IOException("Kubernetes API returned " + response.statusCode());
        }
        return new JsonObject(response.body());
    }
}
