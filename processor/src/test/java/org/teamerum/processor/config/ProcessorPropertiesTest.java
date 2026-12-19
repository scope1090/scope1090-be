package org.teamerum.processor.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.processor.config.ProcessorProperties.Ctx;
import org.teamerum.processor.config.ProcessorProperties.Event;
import org.teamerum.processor.config.ProcessorProperties.Geofence;
import org.teamerum.processor.config.ProcessorProperties.Lateness;
import org.teamerum.processor.config.ProcessorProperties.Phase;
import org.teamerum.processor.config.ProcessorProperties.Punctuate;
import org.teamerum.processor.config.ProcessorProperties.Stale;
import org.teamerum.processor.config.ProcessorProperties.StaticData;
import org.teamerum.processor.config.ProcessorProperties.Validation;

class ProcessorPropertiesTest {

    private static Validation validation() {
        return new Validation(1800.0, 3, -1500, 60000, 1500.0, 5000L, 86_400_000L);
    }

    private static Lateness lateness() {
        return new Lateness(600_000L);
    }

    private static Stale stale() {
        return new Stale(300_000L, 600_000L);
    }

    private static Ctx ctx() {
        return new Ctx(1_800_000L, 600_000L);
    }

    private static Punctuate punctuate() {
        return new Punctuate(30_000L);
    }

    private static Geofence geofence() {
        return new Geofence(15.0, 20.0, 10000);
    }

    private static Phase phase() {
        return new Phase(500, -500, 18000);
    }

    private static Event event() {
        return new Event(-6000);
    }

    private static StaticData staticData() {
        return new StaticData("../infra/data/airports.csv");
    }

    private static ProcessorProperties props(Stale stale, Ctx ctx) {
        return new ProcessorProperties(
                validation(),
                lateness(),
                stale,
                ctx,
                punctuate(),
                geofence(),
                10.0,
                10.0,
                phase(),
                event(),
                staticData());
    }

    @Test
    void 명세_기본값으로_생성된다() {
        ProcessorProperties props = props(stale(), ctx());

        assertThat(props.validation().maxImpliedSpeedKt()).isEqualTo(1800.0);
        assertThat(props.validation().altMinFt()).isEqualTo(-1500);
        assertThat(props.stale().tombstoneMs()).isEqualTo(600_000L);
        assertThat(props.ctx().retentionMs()).isEqualTo(1_800_000L);
        assertThat(props.phase().descentFpm()).isEqualTo(-500);
        assertThat(props.event().rapidDescentFpm()).isEqualTo(-6000);
        assertThat(props.staticData().airportsCsv()).isEqualTo("../infra/data/airports.csv");
    }

    @Test
    void 하위_설정이_없으면_거부한다() {
        assertThatThrownBy(() ->
                        new ProcessorProperties(
                                null,
                                lateness(),
                                stale(),
                                ctx(),
                                punctuate(),
                                geofence(),
                                10.0,
                                10.0,
                                phase(),
                                event(),
                                staticData()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("validation");
        assertThatThrownBy(() ->
                        new ProcessorProperties(
                                validation(),
                                lateness(),
                                stale(),
                                ctx(),
                                punctuate(),
                                geofence(),
                                10.0,
                                10.0,
                                phase(),
                                event(),
                                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("static");
    }

    @Test
    void tombstone_시각이_ctx_보관_시간_이상이면_거부한다() {
        assertThatThrownBy(() -> props(new Stale(300_000L, 1_800_000L), ctx()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tombstone");
        assertThatThrownBy(() -> props(new Stale(300_000L, 2_000_000L), ctx()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 신호_끊김_시각이_tombstone_시각_이상이면_거부한다() {
        assertThatThrownBy(() -> new Stale(600_000L, 600_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Stale(700_000L, 600_000L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 고도_하한이_상한_이상이거나_없으면_거부한다() {
        assertThatThrownBy(
                        () -> new Validation(1800.0, 3, 60000, 60000, 1500.0, 5000L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Validation(1800.0, 3, null, 60000, 1500.0, 5000L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Validation(1800.0, 3, -1500, null, 1500.0, 5000L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 순간이동_횟수와_속도_상한과_허용치가_양수가_아니면_거부한다() {
        assertThatThrownBy(() -> new Validation(0.0, 3, -1500, 60000, 1500.0, 5000L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> new Validation(1800.0, 0, -1500, 60000, 1500.0, 5000L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Validation(1800.0, 3, -1500, 60000, 0.0, 5000L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Validation(1800.0, 3, -1500, 60000, 1500.0, 0L, 86_400_000L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 도착_시각_점프_허용치가_양수가_아니면_거부한다() {
        assertThatThrownBy(() -> new Validation(1800.0, 3, -1500, 60000, 1500.0, 5000L, 0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Validation(1800.0, 3, -1500, 60000, 1500.0, 5000L, -1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 시간_값이_0_이하면_거부한다() {
        assertThatThrownBy(() -> new Lateness(0L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Punctuate(0L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ctx(0L, 600_000L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ctx(1_800_000L, 0L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 지오펜스_이탈_거리가_진입_거리보다_작으면_거부한다() {
        assertThatThrownBy(() -> new Geofence(20.0, 15.0, 10000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new Geofence(15.0, 15.0, 10000).exitKm()).isEqualTo(15.0);
    }

    @Test
    void phase_하강_기준이_상승_기준_이상이거나_없으면_거부한다() {
        assertThatThrownBy(() -> new Phase(500, 500, 18000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Phase(500, null, 18000))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 급강하_기준이_음수가_아니거나_없으면_거부한다() {
        assertThatThrownBy(() -> new Event(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Event(6000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Event(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 공항_csv_경로가_비어_있으면_거부한다() {
        assertThatThrownBy(() -> new StaticData(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StaticData("  ")).isInstanceOf(IllegalArgumentException.class);
    }
}
