package org.teamerum.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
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
import org.teamerum.common.model.StateFlag;
import tools.jackson.databind.JsonNode;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.bootstrap-servers=localhost:1")
@DirtiesContext
class ApiAircraftDetailIT {

    @LocalServerPort int port;
    @MockitoBean LiveIndex index;
    @MockitoBean AircraftReader reader;

    @BeforeEach
    void ready() {
        when(index.ready()).thenReturn(true);
        when(index.streamNowMs()).thenReturn(13_500L);
    }

    @Test
    void 상태_필드와_계산_필드를_감싸지_않은_객체로_응답한다() throws Exception {
        when(reader.find("71be12"))
                .thenReturn(
                        Optional.of(
                                new AircraftState(
                                        1,
                                        "71be12",
                                        "KAL123",
                                        null,
                                        37.46,
                                        126.44,
                                        12000,
                                        null,
                                        280.5,
                                        null,
                                        null,
                                        false,
                                        null,
                                        10_000,
                                        10_100,
                                        "adsb_fi",
                                        null,
                                        500,
                                        Phase.DESCENT,
                                        List.of(StateFlag.ALT_SUSPECT),
                                        null)));

        var response = get("71be12");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Json.mapper().readTree(response.body()))
                .isEqualTo(
                        Json.mapper()
                                .readTree(
                                        """
                                        {"schema_version":1,"icao24":"71be12","callsign":"KAL123",
                                         "lat":37.46,"lon":126.44,"alt_baro_ft":12000,"gs_kt":280.5,
                                         "on_ground":false,"ts_event_ms":10000,"ts_ingest_ms":10100,
                                         "source":"adsb_fi","first_seen_ms":500,"phase":"DESCENT",
                                         "flags":["ALT_SUSPECT"],
                                         "age_sec":3,"stale":false,"quality":"SUSPECT"}
                                        """));
    }

    @Test
    void 없는_항공기는_404_NOT_FOUND다() throws Exception {
        when(reader.find(anyString())).thenReturn(Optional.empty());

        assertError(get("71be12"), 404, "NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {"71BE12", "71be1", "71be123", "zzzzzz"})
    void icao24_형식이_틀리면_조회하지_않고_400이다(String icao24) throws Exception {
        var error = assertError(get(icao24), 400, "INVALID_PARAMETER");

        assertThat(error.get("details").get("param").asString()).isEqualTo("icao24");
        verifyNoInteractions(reader);
    }

    @Test
    void 상태_복원_전에는_503_NOT_READY다() throws Exception {
        when(index.ready()).thenReturn(false);

        assertError(get("71be12"), 503, "NOT_READY");
        verifyNoInteractions(reader);
    }

    @Test
    void 준비됐어도_stream_now_ms가_없으면_503_NOT_READY다() throws Exception {
        when(index.streamNowMs()).thenReturn(null);

        assertError(get("71be12"), 503, "NOT_READY");
        verifyNoInteractions(reader);
    }

    @Test
    void Redis_조회에_실패하면_503_UPSTREAM_UNAVAILABLE이다() throws Exception {
        when(reader.find(anyString()))
                .thenThrow(new AircraftStoreUnavailableException(new RuntimeException()));

        assertError(get("71be12"), 503, "UPSTREAM_UNAVAILABLE");
    }

    @Test
    void 상태를_복원할_수_없으면_500_INTERNAL_ERROR다() throws Exception {
        when(reader.find(anyString()))
                .thenThrow(new CorruptAircraftStateException("secret detail", null));

        var error = assertError(get("71be12"), 500, "INTERNAL_ERROR");

        assertThat(error.toString()).doesNotContain("secret detail");
    }

    private JsonNode assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        var error = Json.mapper().readTree(response.body()).get("error");
        assertThat(error).as(response.body()).isNotNull();
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
        return error;
    }

    private HttpResponse<String> get(String icao24) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + port
                                                    + "/api/v1/aircraft/"
                                                    + icao24))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
