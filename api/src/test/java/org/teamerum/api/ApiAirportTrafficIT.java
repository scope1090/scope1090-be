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
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;
import org.teamerum.common.Json;
import org.teamerum.common.geo.Airport;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiAirportTrafficIT {

    private static final long NOW = 1_765_595_003_000L;
    private static final Airport RKSI =
            new Airport("RKSI", "Incheon", 37.4602, 126.4407, 23, "KR", "ICN");

    @LocalServerPort int port;
    @MockitoBean LiveIndex index;
    @MockitoBean EventReader reader;
    @MockitoBean AirportDirectory airports;

    @BeforeEach
    void ready() {
        when(index.ready()).thenReturn(true);
        when(index.streamNowMs()).thenReturn(NOW);
        when(airports.available()).thenReturn(true);
        when(airports.find("RKSI")).thenReturn(Optional.of(RKSI));
        when(airports.find("RKPC")).thenReturn(Optional.empty());
        when(index.candidatesIn(any())).thenReturn(List.of());
        when(reader.find(any())).thenReturn(List.of());
    }

    @Test
    void 구역_안_항공기와_이륙_착륙_이벤트와_집계를_응답한다() throws Exception {
        when(index.candidatesIn(any()))
                .thenReturn(
                        List.of(
                                TestStates.at("71be02", NOW, 37.47, 126.45, 800),
                                TestStates.at("71be01", NOW, 37.4602, 126.4407, 0),
                                TestStates.at("71be03", NOW, 37.7, 126.4407, 9000)));
        when(reader.find(any()))
                .thenAnswer(invocation -> {
                    EventQuery query = invocation.getArgument(0);
                    return "TAKEOFF".equals(query.type())
                            ? List.of(event("TAKEOFF", "71be01", NOW - 60_000))
                            : List.of(
                                    event("LANDING", "71be02", NOW - 30_000),
                                    event("LANDING", "71be04", NOW - 600_000));
                });

        var response = get("RKSI", "");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = Json.mapper().readTree(response.body());
        assertThat(body.get("stream_now_ms").asLong()).isEqualTo(NOW);
        assertThat(body.get("window_min").asInt()).isEqualTo(60);
        assertThat(body.get("airport").get("icao").asString()).isEqualTo("RKSI");
        assertThat(body.get("airport").get("name").asString()).isEqualTo("Incheon");
        assertThat(body.get("airport").get("lat").asDouble()).isEqualTo(37.4602);
        assertThat(body.get("counts").get("aircraft").asInt()).isEqualTo(2);
        assertThat(body.get("counts").get("takeoff").asInt()).isEqualTo(1);
        assertThat(body.get("counts").get("landing").asInt()).isEqualTo(2);
        assertThat(body.get("aircraft")).hasSize(2);
        assertThat(body.get("aircraft").get(0).get("icao24").asString()).isEqualTo("71be01");
        assertThat(body.get("aircraft").get(1).get("icao24").asString()).isEqualTo("71be02");
        assertThat(body.get("events")).hasSize(3);
        assertThat(body.get("events").get(0).get("event_id").asString())
                .isEqualTo("LANDING:71be02:" + (NOW - 30_000));
        assertThat(body.get("events").get(1).get("type").asString()).isEqualTo("TAKEOFF");
        assertThat(body.get("events").get(2).get("ts_event_ms").asLong()).isEqualTo(NOW - 600_000);
    }

    @Test
    void 이벤트는_창_시작_시각부터_공항별로_이륙과_착륙을_따로_조회한다() throws Exception {
        get("RKSI", "?window_min=30");

        var captor = ArgumentCaptor.forClass(EventQuery.class);
        verify(reader, org.mockito.Mockito.times(2)).find(captor.capture());
        assertThat(captor.getAllValues())
                .containsExactlyInAnyOrder(
                        new EventQuery("TAKEOFF", null, "RKSI", NOW - 30 * 60_000L, null, 1000),
                        new EventQuery("LANDING", null, "RKSI", NOW - 30 * 60_000L, null, 1000));
    }

    @Test
    void 아무것도_없으면_빈_배열과_0건으로_200이다() throws Exception {
        var response = get("RKSI", "");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = Json.mapper().readTree(response.body());
        assertThat(body.get("aircraft")).isEmpty();
        assertThat(body.get("events")).isEmpty();
        assertThat(body.get("counts").get("aircraft").asInt()).isZero();
        assertThat(body.get("counts").get("takeoff").asInt()).isZero();
        assertThat(body.get("counts").get("landing").asInt()).isZero();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"?window_min=0", "?window_min=1441", "?window_min=x", "?window_min=1.5"})
    void window_min이_잘못되면_400이다(String query) throws Exception {
        var error = assertError(get("RKSI", query), 400);

        assertThat(error.get("code").asString()).isEqualTo("INVALID_PARAMETER");
        assertThat(error.get("details").get("param").asString()).isEqualTo("window_min");
        verifyNoInteractions(reader);
    }

    @ParameterizedTest
    @ValueSource(strings = {"rksi", "RKS", "RKSIX", "RK1I"})
    void 공항_코드_형식이_틀리면_400이다(String icao) throws Exception {
        var error = assertError(get(icao, ""), 400);

        assertThat(error.get("details").get("param").asString()).isEqualTo("icao");
        verifyNoInteractions(reader);
    }

    @Test
    void 없는_공항이면_404다() throws Exception {
        var error = assertError(get("RKPC", ""), 404);

        assertThat(error.get("code").asString()).isEqualTo("NOT_FOUND");
        verifyNoInteractions(reader);
    }

    @Test
    void 준비_전이면_503_NOT_READY다() throws Exception {
        when(index.ready()).thenReturn(false);

        var error = assertError(get("RKSI", ""), 503);

        assertThat(error.get("code").asString()).isEqualTo("NOT_READY");
        verifyNoInteractions(reader);
    }

    @Test
    void 공항_데이터를_읽지_못했으면_503_UPSTREAM_UNAVAILABLE이다() throws Exception {
        when(airports.available()).thenReturn(false);

        var error = assertError(get("RKSI", ""), 503);

        assertThat(error.get("code").asString()).isEqualTo("UPSTREAM_UNAVAILABLE");
        verifyNoInteractions(reader);
    }

    @Test
    void MySQL_조회에_실패하면_503_UPSTREAM_UNAVAILABLE이다() throws Exception {
        when(reader.find(any()))
                .thenThrow(new EventStoreUnavailableException(new RuntimeException("secret")));

        var response = get("RKSI", "");

        var error = assertError(response, 503);
        assertThat(error.get("code").asString()).isEqualTo("UPSTREAM_UNAVAILABLE");
        assertThat(response.body()).doesNotContain("secret");
    }

    private static EventView event(String type, String icao24, long ts) {
        return new EventView(
                type + ":" + icao24 + ":" + ts,
                type,
                icao24,
                null,
                ts,
                37.46,
                126.44,
                "RKSI",
                null);
    }

    private JsonNode assertError(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        var error = Json.mapper().readTree(response.body()).get("error");
        assertThat(error).as(response.body()).isNotNull();
        assertThat(error.get("message").asString()).isNotBlank();
        return error;
    }

    private HttpResponse<String> get(String icao, String query) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + port
                                                    + "/api/v1/airports/"
                                                    + icao
                                                    + "/traffic"
                                                    + query))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
