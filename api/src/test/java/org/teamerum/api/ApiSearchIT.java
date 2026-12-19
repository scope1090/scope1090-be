package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiSearchIT {

    @LocalServerPort int port;
    @Autowired LiveIndex index;

    @BeforeEach
    void ready() {
        index.apply(TestStates.named("71be01", "KAL123"));
        index.apply(TestStates.named("71be02", "AAR9"));
        index.markReady();
    }

    @Test
    void search는_상세_경로가_아니라_검색으로_매칭된다() throws Exception {
        var response = get("?q=kal");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = Json.mapper().readTree(response.body());
        assertThat(body.get("count").asInt()).isEqualTo(1);
        assertThat(body.get("stream_now_ms").asLong()).isEqualTo(1_000);
        assertThat(body.get("aircraft").get(0).get("icao24").asString()).isEqualTo("71be01");
        assertThat(body.get("aircraft").get(0).get("callsign").asString()).isEqualTo("KAL123");
        assertThat(body.get("aircraft").get(0).get("quality").asString()).isEqualTo("OK");
    }

    @Test
    void 결과가_없으면_빈_목록이다() throws Exception {
        var body = Json.mapper().readTree(get("?q=zzzz").body());

        assertThat(body.get("count").asInt()).isZero();
        assertThat(body.get("aircraft")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?q=", "?q=a", "?q=abcdefghi"})
    void q가_없거나_2자_미만_8자_초과면_400이다(String query) throws Exception {
        var response = get(query);

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode error = Json.mapper().readTree(response.body()).get("error");
        assertThat(error.get("code").asString()).isEqualTo("INVALID_PARAMETER");
        assertThat(error.get("details").get("param").asString()).isEqualTo("q");
    }

    private HttpResponse<String> get(String query) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + port
                                                    + "/api/v1/aircraft/search"
                                                    + query))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
