package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiAircraftListIT {

    private static final String KOREA = "min_lat=33&min_lon=124&max_lat=39&max_lon=132";

    @LocalServerPort int port;
    @MockitoBean LiveIndex index;
    @MockitoBean AircraftReader reader;

    @BeforeEach
    void ready() {
        when(index.ready()).thenReturn(true);
        when(index.streamNowMs()).thenReturn(13_500L);
    }

    @Test
    void 기준_시각_건수_잘림_여부와_AircraftView_목록을_응답한다() throws Exception {
        stored(state("71be01", 36, 128, 12000));

        var response = get(KOREA);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Json.mapper().readTree(response.body()))
                .isEqualTo(
                        Json.mapper()
                                .readTree(
                                        """
                                        {"stream_now_ms":13500,"count":1,"truncated":false,
                                         "aircraft":[{"schema_version":1,"icao24":"71be01",
                                           "lat":36.0,"lon":128.0,"alt_baro_ft":12000,
                                           "ts_event_ms":10000,"ts_ingest_ms":10100,
                                           "source":"adsb_fi","first_seen_ms":500,"phase":"CRUISE",
                                           "flags":[],"age_sec":3,"stale":false,"quality":"OK"}]}
                                        """));
    }

    @Test
    void 후보_중_bbox_밖의_항공기는_제외한다() throws Exception {
        stored(state("71be01", 36, 128, null), state("71be02", 39.01, 128, null));

        assertThat(icao24s(get(KOREA))).containsExactly("71be01");
    }

    @Test
    void bbox_중심에서_가까운_순이고_거리가_같으면_icao24_순이다() throws Exception {
        stored(
                state("71be01", 38, 131, null),
                state("71be03", 36.5, 128, null),
                state("71be02", 36.5, 128, null),
                state("71be04", 36, 128, null));

        assertThat(icao24s(get(KOREA))).containsExactly("71be04", "71be02", "71be03", "71be01");
    }

    @Test
    void 날짜변경선을_넘는_bbox의_중심도_변경선을_반영한다() throws Exception {
        stored(state("71be01", 15, 171, null), state("71be02", 15, -176, null));

        assertThat(icao24s(get("min_lat=10&min_lon=170&max_lat=20&max_lon=-160")))
                .containsExactly("71be02", "71be01");
    }

    @Test
    void 고도_필터는_limit보다_먼저_적용한다() throws Exception {
        stored(
                state("71be01", 36, 128, 1000),
                state("71be02", 36.1, 128, 1000),
                state("71be03", 36.2, 128, 1000),
                state("71be04", 38.9, 131.9, 30000));

        var response = get(KOREA + "&min_alt_ft=10000&limit=3");

        assertThat(icao24s(response)).containsExactly("71be04");
        assertThat(body(response).get("truncated").asBoolean()).isFalse();
    }

    @Test
    void min_alt_ft를_0으로_지정해도_고도가_없는_항공기는_제외한다() throws Exception {
        stored(state("71be01", 36, 128, null), state("71be02", 36, 128, 0));

        assertThat(icao24s(get(KOREA + "&min_alt_ft=0"))).containsExactly("71be02");
    }

    @ParameterizedTest
    @CsvSource({"1, 1, true", "2, 2, false", "3, 2, false"})
    void 조건에_맞는_건수가_limit을_넘을_때만_truncated다(int limit, int count, boolean truncated)
            throws Exception {
        stored(state("71be01", 36, 128, null), state("71be02", 37, 128, null));

        var body = body(get(KOREA + "&limit=" + limit));

        assertThat(body.get("count").asInt()).isEqualTo(count);
        assertThat(body.get("truncated").asBoolean()).isEqualTo(truncated);
    }

    @Test
    void limit의_기본값은_1000이다() throws Exception {
        when(reader.findIn(any()))
                .thenReturn(
                        java.util.stream.IntStream.range(0, 1001)
                                .mapToObj(i -> state("%06x".formatted(i), 36, 128, null))
                                .toList());

        var body = body(get(KOREA));

        assertThat(body.get("count").asInt()).isEqualTo(1000);
        assertThat(body.get("truncated").asBoolean()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "min_lon=124&max_lat=39&max_lon=132, min_lat",
        "min_lat=33&max_lat=39&max_lon=132, min_lon",
        "min_lat=33&min_lon=124&max_lon=132, max_lat",
        "min_lat=33&min_lon=124&max_lat=39, max_lon",
        "min_lat=abc&min_lon=124&max_lat=39&max_lon=132, min_lat",
        "min_lat=NaN&min_lon=124&max_lat=39&max_lon=132, min_lat",
        "min_lat=33&min_lon=Infinity&max_lat=39&max_lon=132, min_lon",
        "min_lat=33&min_lon=124&max_lat=91&max_lon=132, max_lat",
        "min_lat=33&min_lon=124&max_lat=39&max_lon=181, max_lon",
        KOREA + "&limit=0, limit",
        KOREA + "&limit=5001, limit",
        KOREA + "&limit=ten, limit",
        KOREA + "&min_alt_ft=1.5, min_alt_ft"
    })
    void 잘못된_파라미터는_조회하지_않고_400_INVALID_PARAMETER다(String query, String param) throws Exception {
        var error = assertError(get(query), 400, "INVALID_PARAMETER");

        assertThat(error.get("details").get("param").asString()).isEqualTo(param);
        verifyNoInteractions(reader);
    }

    @Test
    void min_lat가_max_lat보다_크면_400_INVALID_BBOX다() throws Exception {
        assertError(get("min_lat=39&min_lon=124&max_lat=33&max_lon=132"), 400, "INVALID_BBOX");
        verifyNoInteractions(reader);
    }

    @Test
    void 상태_복원_전에는_503_NOT_READY다() throws Exception {
        when(index.ready()).thenReturn(false);

        assertError(get(KOREA), 503, "NOT_READY");
        verifyNoInteractions(reader);
    }

    @Test
    void Redis_조회에_실패하면_503_UPSTREAM_UNAVAILABLE이다() throws Exception {
        when(reader.findIn(any()))
                .thenThrow(new AircraftStoreUnavailableException(new RuntimeException()));

        assertError(get(KOREA), 503, "UPSTREAM_UNAVAILABLE");
    }

    @Test
    void 전부_복원할_수_없으면_500_INTERNAL_ERROR다() throws Exception {
        when(reader.findIn(any()))
                .thenThrow(new CorruptAircraftStateException("secret detail", null));

        var error = assertError(get(KOREA), 500, "INTERNAL_ERROR");

        assertThat(error.toString()).doesNotContain("secret detail");
    }

    private void stored(AircraftState... states) {
        when(reader.findIn(any())).thenReturn(List.of(states));
    }

    private static AircraftState state(String icao24, double lat, double lon, Integer altBaroFt) {
        return new AircraftState(
                1,
                icao24,
                null,
                null,
                lat,
                lon,
                altBaroFt,
                null,
                null,
                null,
                null,
                null,
                null,
                10_000,
                10_100,
                "adsb_fi",
                null,
                500,
                Phase.CRUISE,
                List.of(),
                null);
    }

    private List<String> icao24s(HttpResponse<String> response) {
        return body(response)
                .get("aircraft")
                .valueStream()
                .map(item -> item.get("icao24").asString())
                .toList();
    }

    private JsonNode body(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return Json.mapper().readTree(response.body());
    }

    private JsonNode assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        var error = Json.mapper().readTree(response.body()).get("error");
        assertThat(error).as(response.body()).isNotNull();
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
        return error;
    }

    private HttpResponse<String> get(String query) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + port
                                                    + "/api/v1/aircraft?"
                                                    + query))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
