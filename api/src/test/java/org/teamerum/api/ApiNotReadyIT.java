package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.teamerum.common.Json;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiNotReadyIT {

    @LocalServerPort int port;

    @Test
    void 상태_토픽을_읽기_전에는_readiness가_DOWN이고_status는_준비_전으로_응답한다() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            assertThat(get(client, "/actuator/health/readiness").statusCode()).isEqualTo(503);

            var response = get(client, "/api/v1/status");
            assertThat(response.statusCode()).isEqualTo(200);
            var status = Json.mapper().readTree(response.body());
            assertThat(status.get("ready").asBoolean()).isFalse();
            assertThat(status.get("count").asInt()).isZero();
            assertThat(status.has("stream_now_ms")).isFalse();
        }
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
