package org.teamerum.collector.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.teamerum.common.geo.Bbox;

@SpringBootTest
class CollectorPropertiesTest {

    @Autowired CollectorProperties props;

    @Test
    void application_yml_값이_읽힌다() {
        assertThat(props.bbox().minLat()).isEqualTo(33.0);
        assertThat(props.bbox().maxLon()).isEqualTo(132.0);
        assertThat(props.adsb().pollIntervalMs()).isEqualTo(5000);
        assertThat(props.adsb().rateLimitBackoffMs()).isEqualTo(10000);
        assertThat(props.adsb().circles()).hasSize(2);
        assertThat(props.adsb().circles().get(1).lon()).isEqualTo(130.0);
        assertThat(props.adsb().circles().get(1).nm()).isEqualTo(250);
    }

    @Test
    void 원이_비어_있으면_거부한다() {
        assertThatThrownBy(() -> adsb(1200, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 호출_간격이_1초_미만이면_거부한다() {
        assertThatThrownBy(() -> adsb(500, List.of(new CollectorProperties.Circle(36, 125, 250))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 반경이_250nm를_넘으면_거부한다() {
        assertThatThrownBy(() -> new CollectorProperties.Circle(36, 125, 251))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void source_기본값은_application_yml에서_adsb_fi다() {
        assertThat(props.source()).isEqualTo("adsb_fi");
    }

    @Test
    void source를_생략하면_adsb_fi로_본다() {
        assertThat(properties(null).source()).isEqualTo("adsb_fi");
        assertThat(properties(" ").source()).isEqualTo("adsb_fi");
    }

    @Test
    void 허용된_source는_그대로_받는다() {
        assertThat(properties("adsb_fi").source()).isEqualTo("adsb_fi");
        assertThat(properties("adsb_lol").source()).isEqualTo("adsb_lol");
        assertThat(properties("replay").source()).isEqualTo("replay");
    }

    @Test
    void 허용되지_않은_source는_거부한다() {
        assertThatThrownBy(() -> properties("opensky"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties("REPLAY")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties("foo")).isInstanceOf(IllegalArgumentException.class);
    }

    private static CollectorProperties properties(String source) {
        return new CollectorProperties(
                source,
                new Bbox(33, 124, 39, 132),
                adsb(1200, List.of(new CollectorProperties.Circle(36, 125, 250))));
    }

    private static CollectorProperties.Adsb adsb(
            long callGapMs, List<CollectorProperties.Circle> circles) {
        return new CollectorProperties.Adsb(
                "https://example.test", 5000, callGapMs, 10000, 60000, 3000, 5000, circles);
    }
}
