package io.quarkusdroneshop.homeoffice.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import io.quarkusdroneshop.homeoffice.viewmodels.PodStatus;
import io.quarkusdroneshop.homeoffice.viewmodels.PodStatusInput;

class PodStatusResourceTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        System.clearProperty("K8S_API_URL_A");
        System.clearProperty("K8S_TOKEN_A");
        if (server != null) {
            server.stop(0);
        }
    }

    private static PodStatusInput input(String name, String cluster) {
        PodStatusInput input = new PodStatusInput();
        input.name = name;
        input.cluster = cluster;
        return input;
    }

    private void api(int status) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            boolean allowed = "Bearer t".equals(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"items\":[]}".getBytes(StandardCharsets.UTF_8);
            // 使用量の API は使えなくても、Pod の状態は返す
            int code = !allowed ? 403 : exchange.getRequestURI().getPath().startsWith("/apis/") ? 404 : status;
            exchange.sendResponseHeaders(code, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        System.setProperty("K8S_API_URL_A", "http://127.0.0.1:" + server.getAddress().getPort());
        System.setProperty("K8S_TOKEN_A", "t");
    }

    private static List<PodStatus> ask(PodStatusInput... inputs) {
        return new PodStatusResource().podStatuses(List.of(inputs));
    }

    private static String anyName() {
        return PodStatusParser.DEPLOYMENTS.keySet().iterator().next();
    }

    @Test
    void readsTheClusterAndIgnoresUnknownNames() throws IOException {
        api(200);
        List<PodStatus> results = ask(input(anyName(), "a-cluster"), input("nope", "a-cluster"),
                input(anyName(), "x-cluster"));
        assertEquals(1, results.size());
    }

    @Test
    void reportsUnknownWhenTheApiRefusesOrIsNotConfigured() throws IOException {
        assertEquals("UNKNOWN", ask(input(anyName(), "a-cluster")).get(0).status);
        api(500);
        assertEquals("UNKNOWN", ask(input(anyName(), "a-cluster")).get(0).status);
        assertTrue(new PodStatusResource().podStatuses(null).isEmpty());
    }
}
