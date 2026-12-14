package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.DlqReason;

class ReportValidatorTest {

    private static final long SKEW_MS = 5000;
    private static final long INGEST_MS = 1_700_000_000_000L;

    private final ReportValidator validator = new ReportValidator(SKEW_MS);

    private static AircraftReport.Builder base() {
        return AircraftReport.builder()
                .icao24("abc123")
                .lat(37.5)
                .lon(127.0)
                .tsEventMs(INGEST_MS - 1000)
                .tsIngestMs(INGEST_MS)
                .source(AircraftReport.SOURCE_ADSB_FI);
    }

    @Test
    void 정상_점은_통과한다() {
        assertThat(validator.validate(base().build())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ABC123", "abc12", "abc1234", "abcxyz", "", " abc123"})
    void icao24가_형식에_맞지_않으면_INVALID_ICAO24(String icao24) {
        assertThat(validator.validate(base().icao24(icao24).build()))
                .contains(DlqReason.INVALID_ICAO24);
    }

    @Test
    void icao24가_null이어도_예외_없이_INVALID_ICAO24() {
        AircraftReport report =
                new AircraftReport(
                        AircraftReport.SCHEMA_VERSION,
                        null,
                        null,
                        null,
                        37.5,
                        127.0,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        INGEST_MS - 1000,
                        INGEST_MS,
                        AircraftReport.SOURCE_ADSB_FI,
                        null);

        assertThat(validator.validate(report)).contains(DlqReason.INVALID_ICAO24);
    }

    @ParameterizedTest
    @CsvSource({
        "90.0, 127.0",
        "-90.0, 127.0",
        "37.5, 180.0",
        "37.5, -180.0",
    })
    void 위경도_경계값_안쪽은_통과한다(double lat, double lon) {
        assertThat(validator.validate(base().lat(lat).lon(lon).build())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "90.0001, 127.0",
        "-90.0001, 127.0",
        "37.5, 180.0001",
        "37.5, -180.0001",
        "NaN, 127.0",
        "37.5, NaN",
    })
    void 위경도_범위_밖이면_LAT_LON_RANGE(double lat, double lon) {
        assertThat(validator.validate(base().lat(lat).lon(lon).build()))
                .contains(DlqReason.LAT_LON_RANGE);
    }

    @ParameterizedTest
    @CsvSource({
        "0.0, 0.0",
        "0.0009, 0.0009",
        "-0.0009, -0.0009",
        "0.0, -0.0009",
    })
    void 위경도가_모두_0_근처면_NULL_ISLAND(double lat, double lon) {
        assertThat(validator.validate(base().lat(lat).lon(lon).build()))
                .contains(DlqReason.NULL_ISLAND);
    }

    @ParameterizedTest
    @CsvSource({
        "0.001, 0.0",
        "0.0, 0.001",
        "0.0009, 0.5",
        "37.5, 0.0",
    })
    void 한쪽이라도_0_근처_기준_밖이면_통과한다(double lat, double lon) {
        assertThat(validator.validate(base().lat(lat).lon(lon).build())).isEmpty();
    }

    @Test
    void 사건_시각이_수신_시각_더하기_허용치와_같으면_통과한다() {
        assertThat(validator.validate(base().tsEventMs(INGEST_MS + SKEW_MS).build())).isEmpty();
    }

    @Test
    void 사건_시각이_수신_시각_더하기_허용치를_1ms라도_넘으면_FUTURE_TIMESTAMP() {
        assertThat(validator.validate(base().tsEventMs(INGEST_MS + SKEW_MS + 1).build()))
                .contains(DlqReason.FUTURE_TIMESTAMP);
    }

    @Test
    void 여러_검사에_걸리면_icao24_위경도_미래시각_순으로_먼저_걸린_사유를_돌려준다() {
        AircraftReport badIcaoAndLat = base().icao24("zzzzzz").lat(100.0).build();
        AircraftReport badLatAndFuture = base().lat(100.0).tsEventMs(INGEST_MS + 60_000).build();

        assertThat(validator.validate(badIcaoAndLat)).contains(DlqReason.INVALID_ICAO24);
        assertThat(validator.validate(badLatAndFuture)).contains(DlqReason.LAT_LON_RANGE);
    }
}
