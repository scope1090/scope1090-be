package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.port.TrackStoreUnavailableException;
import org.teamerum.api.track.TrackPoint;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiTrackIT {

    private static final long HOUR = 3_600_000L;
    private static final long NOW = 100 * HOUR;

    @LocalServerPort int port;
    @MockitoBean LiveIndex index;
    @MockitoBean TrackReader reader;

    @BeforeEach
    void ready() {
        when(index.ready()).thenReturn(true);
        when(index.streamNowMs()).thenReturn(NOW);
    }

    @Test
    void 구간과_점을_snake_case로_응답하고_값이_없는_필드는_뺀다() throws Exception {
        when(reader.find("71be12", 1_000L, 5_000L))
                .thenReturn(
                        List.of(
                                new TrackPoint(1_000, 37.5, 126.5, 12000, 280.5, 91.2),
                                new TrackPoint(2_000, 37.6, 126.6, null, null, null)));

        var response = get("71be12", "?from_ms=1000&to_ms=5000");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Json.mapper().readTree(response.body()))
                .isEqualTo(
                        Json.mapper()
                                .readTree(
                                        """
                                        {"icao24":"71be12","from_ms":1000,"to_ms":5000,
                                         "original_count":2,"simplified":false,
                                         "segments":[[
                                          {"ts_event_ms":1000,"lat":37.5,"lon":126.5,
                                           "alt_baro_ft":12000,"gs_kt":280.5,"track_deg":91.2},
                                          {"ts_event_ms":2000,"lat":37.6,"lon":126.6}]]}
                                        """));
    }

    @Test
    void 기록이_없으면_빈_구간으로_200이다() throws Exception {
        when(reader.find(anyString(), anyLong(), anyLong())).thenReturn(List.of());

        var response = get("71be12", "?from_ms=1&to_ms=2");

        assertThat(response.statusCode()).isEqualTo(200);
        var body = Json.mapper().readTree(response.body());
        assertThat(body.get("original_count").asInt()).isZero();
        assertThat(body.get("segments")).isEmpty();
    }

    @Test
    void 시각을_생략하면_stream_now_ms_기준_6시간이다() throws Exception {
        when(reader.find(anyString(), anyLong(), anyLong())).thenReturn(List.of());

        var body = Json.mapper().readTree(get("71be12", "").body());

        assertThat(body.get("to_ms").asLong()).isEqualTo(NOW);
        assertThat(body.get("from_ms").asLong()).isEqualTo(NOW - 6 * HOUR);
        verify(reader).find("71be12", NOW - 6 * HOUR, NOW);
    }

    @Test
    void to_ms만_주면_그_6시간_전부터다() throws Exception {
        when(reader.find(anyString(), anyLong(), anyLong())).thenReturn(List.of());

        get("71be12", "?to_ms=" + (20 * HOUR));

        verify(reader).find("71be12", 14 * HOUR, 20 * HOUR);
    }

    @Test
    void 점이_max_points를_넘으면_줄여서_simplified_true로_응답한다() throws Exception {
        var points = new java.util.ArrayList<TrackPoint>();
        for (int i = 0; i < 100; i++) {
            points.add(new TrackPoint(i, 35 + i * 0.001, 127 + i * 0.001, null, null, null));
        }
        when(reader.find(anyString(), anyLong(), anyLong())).thenReturn(points);

        var body =
                Json.mapper().readTree(get("71be12", "?from_ms=0&to_ms=1000&max_points=10").body());

        assertThat(body.get("original_count").asInt()).isEqualTo(100);
        assertThat(body.get("simplified").asBoolean()).isTrue();
        assertThat(body.get("segments").get(0).size()).isLessThanOrEqualTo(10);
    }

    @Test
    void 범위가_24시간을_넘으면_400_from_ms다() throws Exception {
        var error = assertError(get("71be12", "?from_ms=0&to_ms=" + (24 * HOUR + 1)), 400);

        assertThat(error.get("details").get("param").asString()).isEqualTo("from_ms");
        verifyNoInteractions(reader);
    }

    @Test
    void 정확히_24시간은_허용한다() throws Exception {
        when(reader.find(anyString(), anyLong(), anyLong())).thenReturn(List.of());

        assertThat(get("71be12", "?from_ms=0&to_ms=" + (24 * HOUR)).statusCode()).isEqualTo(200);
        verify(reader).find(eq("71be12"), eq(0L), eq(24 * HOUR));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "?from_ms=abc&to_ms=2",
                "?from_ms=1&to_ms=1.5",
                "?from_ms=-1&to_ms=2",
                "?from_ms=5&to_ms=2",
                "?from_ms=1&to_ms=2&max_points=1",
                "?from_ms=1&to_ms=2&max_points=10001",
                "?from_ms=1&to_ms=2&max_points=x",
                "?from_ms=1&to_ms=2&simplify=yes"
            })
    void 잘못된_파라미터는_조회하지_않고_400이다(String query) throws Exception {
        assertError(get("71be12", query), 400);
        verifyNoInteractions(reader);
    }

    @ParameterizedTest
    @ValueSource(strings = {"71BE12", "71be1", "zzzzzz"})
    void icao24_형식이_틀리면_400이다(String icao24) throws Exception {
        var error = assertError(get(icao24, "?from_ms=1&to_ms=2"), 400);

        assertThat(error.get("details").get("param").asString()).isEqualTo("icao24");
        verifyNoInteractions(reader);
    }

    @Test
    void 시각을_생략했는데_준비_전이면_503_NOT_READY다() throws Exception {
        when(index.ready()).thenReturn(false);

        var error = assertError(get("71be12", ""), 503);

        assertThat(error.get("code").asString()).isEqualTo("NOT_READY");
        verifyNoInteractions(reader);
    }

    @Test
    void 시각을_모두_주면_준비_전에도_조회한다() throws Exception {
        when(index.ready()).thenReturn(false);
        when(reader.find(anyString(), anyLong(), anyLong())).thenReturn(List.of());

        assertThat(get("71be12", "?from_ms=1&to_ms=2").statusCode()).isEqualTo(200);
    }

    @Test
    void MySQL_조회에_실패하면_503_UPSTREAM_UNAVAILABLE이다() throws Exception {
        when(reader.find(anyString(), anyLong(), anyLong()))
                .thenThrow(new TrackStoreUnavailableException(new RuntimeException("secret")));

        var response = get("71be12", "?from_ms=1&to_ms=2");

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

    private HttpResponse<String> get(String icao24, String query) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + port
                                                    + "/api/v1/aircraft/"
                                                    + icao24
                                                    + "/track"
                                                    + query))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
