package org.teamerum.collector.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftReport;

class ReportMergerTest {
    private static List<AircraftReport> merged() {
        AdsbParser parser = new AdsbParser(new Bbox(33, 124, 39, 132));
        List<AircraftReport> all = new ArrayList<>();
        for (String name : List.of("adsb_fi_circle0.json", "adsb_fi_circle1.json")) {
            all.addAll(
                    parser.parse(AdsbParserTest.fixture(name), AircraftReport.SOURCE_ADSB_FI, 0L)
                            .reports());
        }
        return ReportMerger.latestPerAircraft(all);
    }

    private static AircraftReport find(List<AircraftReport> reports, String icao24) {
        return reports.stream().filter(r -> r.icao24().equals(icao24)).findFirst().orElseThrow();
    }

    @Test
    void 두_원의_결과를_합치면_항공기마다_한_대만_남는다() {
        assertThat(merged()).hasSize(7);
        assertThat(merged()).extracting(AircraftReport::icao24).doesNotHaveDuplicates();
    }

    @Test
    void 같은_항공기는_ts_event가_큰_점을_남긴다() {
        AircraftReport r = find(merged(), "781bf7");

        assertThat(r.tsEventMs()).isEqualTo(1797164809636L);
        assertThat(r.altBaroFt()).isEqualTo(17425);
    }

    @Test
    void 두_점의_값이_다르면_최신_점의_값을_쓴다() {
        AircraftReport r = find(merged(), "71bf10");

        assertThat(r.tsEventMs()).isEqualTo(1797164809440L);
        assertThat(r.vrateFpm()).isEqualTo(0);
    }

    @Test
    void ts_event가_같으면_먼저_온_점을_남긴다() {
        AircraftReport r = find(merged(), "71c063");

        assertThat(r.tsEventMs()).isEqualTo(1797164757564L);
    }
}
