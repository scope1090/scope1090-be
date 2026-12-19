package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.StringReader;
import org.junit.jupiter.api.Test;
import org.teamerum.common.geo.AirportIndex;

class GeofenceRuleTest {

    private static final double RKSI_LAT = 37.4602;
    private static final double RKSI_LON = 126.4407;
    private static final double RKPK_LAT = 35.1795;
    private static final double RKPK_LON = 128.9382;

    private static final double ENTER_KM = 15;
    private static final double EXIT_KM = 20;
    private static final int ALT_MAX_FT = 10000;

    private static final String HEADER =
            "ident,type,name,latitude_deg,longitude_deg,scheduled_service\n";

    private static AirportIndex airports() {
        return AirportIndex.fromCsv(
                new StringReader(
                        HEADER
                                + "RKSI,large_airport,Incheon,37.4602,126.4407,yes\n"
                                + "RKPK,large_airport,Gimhae,35.1795,128.9382,yes\n"));
    }

    private static GeofenceRule rule() {
        return new GeofenceRule(airports(), ENTER_KM, EXIT_KM, ALT_MAX_FT);
    }

    // 위도 0.1도는 약 11.1km, 0.15도는 약 16.7km, 0.2도는 약 22.2km
    private static double lat(double degreesNorthOfRksi) {
        return RKSI_LAT + degreesNorthOfRksi;
    }

    @Test
    void 구역_밖에서_enter_km_안으로_들어오고_고도가_낮으면_진입이다() {
        GeofenceRule.Decision decision = rule().evaluate(null, lat(0.1), RKSI_LON, 3000, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.ENTER);
        assertThat(decision.airportIcao()).isEqualTo("RKSI");
        assertThat(decision.distanceKm()).isCloseTo(11.12, within(0.05));
    }

    @Test
    void 공항에서_enter_km보다_멀면_진입이_아니다() {
        GeofenceRule.Decision decision = rule().evaluate(null, lat(0.15), RKSI_LON, 3000, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 고도가_alt_max_ft_이하이면_진입이고_넘으면_진입이_아니다() {
        assertThat(rule().evaluate(null, lat(0.1), RKSI_LON, ALT_MAX_FT, false).kind())
                .isEqualTo(GeofenceRule.Kind.ENTER);
        assertThat(rule().evaluate(null, lat(0.1), RKSI_LON, ALT_MAX_FT + 1, false).kind())
                .isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 고도를_모르면_지상일_때만_진입이다() {
        assertThat(rule().evaluate(null, lat(0.1), RKSI_LON, null, true).kind())
                .isEqualTo(GeofenceRule.Kind.ENTER);
        assertThat(rule().evaluate(null, lat(0.1), RKSI_LON, null, false).kind())
                .isEqualTo(GeofenceRule.Kind.NONE);
        assertThat(rule().evaluate(null, lat(0.1), RKSI_LON, null, null).kind())
                .isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 지상이면_고도_값과_상관없이_진입이다() {
        assertThat(rule().evaluate(null, lat(0.1), RKSI_LON, 12000, true).kind())
                .isEqualTo(GeofenceRule.Kind.ENTER);
    }

    @Test
    void 이미_구역_안이면_enter_km와_exit_km_사이에서는_이벤트가_없다() {
        GeofenceRule.Decision decision = rule().evaluate("RKSI", lat(0.15), RKSI_LON, 3000, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 이미_구역_안이고_exit_km를_넘으면_이탈이다() {
        GeofenceRule.Decision decision = rule().evaluate("RKSI", lat(0.2), RKSI_LON, 3000, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.EXIT);
        assertThat(decision.airportIcao()).isEqualTo("RKSI");
        assertThat(decision.distanceKm()).isCloseTo(22.24, within(0.05));
    }

    @Test
    void 이탈은_고도와_상관없이_거리로만_판정한다() {
        assertThat(rule().evaluate("RKSI", lat(0.2), RKSI_LON, 30000, false).kind())
                .isEqualTo(GeofenceRule.Kind.EXIT);
        assertThat(rule().evaluate("RKSI", lat(0.05), RKSI_LON, 30000, false).kind())
                .isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 구역_안에서는_고도를_몰라도_이탈하지_않는다() {
        assertThat(rule().evaluate("RKSI", lat(0.05), RKSI_LON, null, null).kind())
                .isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 이미_구역_안이면_다른_공항_근처로_가도_먼저_원래_공항_이탈만_낸다() {
        GeofenceRule.Decision decision = rule().evaluate("RKSI", RKPK_LAT, RKPK_LON, 3000, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.EXIT);
        assertThat(decision.airportIcao()).isEqualTo("RKSI");
    }

    @Test
    void 구역_밖이면_가장_가까운_공항으로_진입한다() {
        GeofenceRule.Decision decision = rule().evaluate(null, RKPK_LAT, RKPK_LON, 500, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.ENTER);
        assertThat(decision.airportIcao()).isEqualTo("RKPK");
        assertThat(decision.distanceKm()).isCloseTo(0.0, within(0.01));
    }

    @Test
    void 기록된_공항이_인덱스에_없으면_거리_없이_이탈로_본다() {
        GeofenceRule.Decision decision = rule().evaluate("XXXX", lat(0.05), RKSI_LON, 3000, false);

        assertThat(decision.kind()).isEqualTo(GeofenceRule.Kind.EXIT);
        assertThat(decision.airportIcao()).isEqualTo("XXXX");
        assertThat(decision.distanceKm()).isNull();
    }

    @Test
    void 공항_인덱스가_비어_있으면_진입하지_않는다() {
        GeofenceRule empty =
                new GeofenceRule(
                        AirportIndex.fromCsv(new StringReader(HEADER)),
                        ENTER_KM,
                        EXIT_KM,
                        ALT_MAX_FT);

        assertThat(empty.evaluate(null, RKSI_LAT, RKSI_LON, 0, true).kind())
                .isEqualTo(GeofenceRule.Kind.NONE);
    }

    @Test
    void 설정이_올바르지_않으면_생성할_수_없다() {
        AirportIndex index = airports();

        assertThatThrownBy(() -> new GeofenceRule(index, 0, EXIT_KM, ALT_MAX_FT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GeofenceRule(index, Double.NaN, EXIT_KM, ALT_MAX_FT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GeofenceRule(index, ENTER_KM, ENTER_KM - 1, ALT_MAX_FT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
