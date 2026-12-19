package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiEventsIT {

    private static final long NOW = 1_765_595_003_000L;

    @LocalServerPort int port;
    @MockitoBean LiveIndex index;
    @MockitoBean EventReader reader;

    @BeforeEach
    void ready() {
        when(index.ready()).thenReturn(true);
        when(index.streamNowMs()).thenReturn(NOW);
    }

    @Test
    void 이벤트를_snake_case로_응답하고_값이_없는_필드는_뺀다() throws Exception {
        when(reader.find(any()))
                .thenReturn(
                        List.of(
                                new EventView(
                                        "TAKEOFF:71be12:2000",
                                        "TAKEOFF",
                                        "71be12",
                                        "KAL123",
                                        2_000,
                                        37.46,
                                        126.44,
                                        "RKSI",
                                        Json.mapper().readTree("{\"airport_match_km\":3.2}")),
                                new EventView(
                                        "SIGNAL_LOST:71be13:1000",
                                        "SIGNAL_LOST",
                                        "71be13",
                                        null,
                                        1_000,
                                        null,
                                        null,
                                        null,
                                        null)));

        var response = get("");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Json.mapper().readTree(response.body()))
                .isEqualTo(
                        Json.mapper()
                                .readTree(
                                        """
                                        {"stream_now_ms":1765595003000,"count":2,"events":[
                                         {"event_id":"TAKEOFF:71be12:2000","type":"TAKEOFF",
                                          "icao24":"71be12","callsign":"KAL123","ts_event_ms":2000,
                                          "lat":37.46,"lon":126.44,"airport_icao":"RKSI",
                                          "details":{"airport_match_km":3.2}},
                                         {"event_id":"SIGNAL_LOST:71be13:1000",
                                          "type":"SIGNAL_LOST","icao24":"71be13",
                                          "ts_event_ms":1000}]}
                                        """));
    }

    @Test
    void 이벤트가_없으면_빈_배열로_200이다() throws Exception {
        when(reader.find(any())).thenReturn(List.of());

        var response = get("");

        assertThat(response.statusCode()).isEqualTo(200);
        var body = Json.mapper().readTree(response.body());
        assertThat(body.get("count").asInt()).isZero();
        assertThat(body.get("events")).isEmpty();
    }

    @Test
    void 쿼리를_조건으로_넘기고_limit_기본값은_100이다() throws Exception {
        when(reader.find(any())).thenReturn(List.of());

        get("?type=LANDING&icao24=71be12&airport=RKSI&from_ms=10&to_ms=20");

        var captor = ArgumentCaptor.forClass(EventQuery.class);
        verify(reader).find(captor.capture());
        assertThat(captor.getValue())
                .isEqualTo(new EventQuery("LANDING", "71be12", "RKSI", 10L, 20L, 100));
    }

    @Test
    void 조건을_주지_않으면_모두_null이고_limit은_그대로_전달한다() throws Exception {
        when(reader.find(any())).thenReturn(List.of());

        get("?limit=1000");

        var captor = ArgumentCaptor.forClass(EventQuery.class);
        verify(reader).find(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new EventQuery(null, null, null, null, null, 1000));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "?type=SQUAWK_EMERGENCY",
                "?type=takeoff",
                "?icao24=71BE12",
                "?icao24=71be1",
                "?airport=rksi",
                "?airport=RKS",
                "?from_ms=abc",
                "?to_ms=1.5",
                "?from_ms=-1",
                "?from_ms=5&to_ms=2",
                "?limit=0",
                "?limit=1001",
                "?limit=x"
            })
    void 잘못된_파라미터는_조회하지_않고_400이다(String query) throws Exception {
        var error = assertError(get(query), 400);

        assertThat(error.get("code").asString()).isEqualTo("INVALID_PARAMETER");
        verifyNoInteractions(reader);
    }

    @Test
    void 잘못된_파라미터의_이름을_details에_담는다() throws Exception {
        assertThat(assertError(get("?airport=x"), 400).get("details").get("param").asString())
                .isEqualTo("airport");
        assertThat(
                        assertError(get("?from_ms=5&to_ms=2"), 400)
                                .get("details")
                                .get("param")
                                .asString())
                .isEqualTo("from_ms");
    }

    @Test
    void 준비_전이면_503_NOT_READY다() throws Exception {
        when(index.ready()).thenReturn(false);

        var error = assertError(get(""), 503);

        assertThat(error.get("code").asString()).isEqualTo("NOT_READY");
        verifyNoInteractions(reader);
    }

    @Test
    void MySQL_조회에_실패하면_503_UPSTREAM_UNAVAILABLE이다() throws Exception {
        when(reader.find(any()))
                .thenThrow(new EventStoreUnavailableException(new RuntimeException("secret")));

        var response = get("");

        var error = assertError(response, 503);
        assertThat(error.get("code").asString()).isEqualTo("UPSTREAM_UNAVAILABLE");
        assertThat(response.body()).doesNotContain("secret");
    }

    private JsonNode assertError(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        var error = Json.mapper().readTree(response.body()).get("error");
        assertThat(error).as(response.body()).isNotNull();
        assertThat(error.get("message").asString()).isNotBlank();
        return error;
    }

    private HttpResponse<String> get(String query) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:" + port + "/api/v1/events" + query))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
