package org.teamerum.collector.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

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

    private static CollectorProperties.Adsb adsb(
            long callGapMs, List<CollectorProperties.Circle> circles) {
        return new CollectorProperties.Adsb(
                "https://example.test", 5000, callGapMs, 10000, 60000, 3000, 5000, circles);
    }
}
