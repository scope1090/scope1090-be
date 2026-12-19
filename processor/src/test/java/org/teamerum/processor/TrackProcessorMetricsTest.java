package org.teamerum.processor;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.teamerum.common.model.DlqReason;

class TrackProcessorMetricsTest {

    private SimpleMeterRegistry registry;
    private TrackProcessorMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new TrackProcessorMetrics(registry);
    }

    private double dropped(DlqReason reason) {
        return registry.get("processor.dropped").tag("reason", reason.name()).counter().count();
    }

    @Test
    void 시작하면_입력_건수는_0이고_모든_제외_사유_카운터가_0으로_등록된다() {
        assertThat(registry.get("processor.records.in").counter().count()).isZero();
        assertThat(registry.find("processor.dropped").counters())
                .hasSize(DlqReason.values().length);
        for (DlqReason reason : DlqReason.values()) {
            assertThat(dropped(reason)).isZero();
        }
    }

    @Test
    void 입력_레코드를_센다() {
        metrics.recordIn();
        metrics.recordIn();
        metrics.recordIn();

        assertThat(registry.get("processor.records.in").counter().count()).isEqualTo(3.0);
    }

    @Test
    void 제외_사유별로_따로_센다() {
        metrics.recordDropped(DlqReason.PARSE_ERROR);
        metrics.recordDropped(DlqReason.LAT_LON_RANGE);
        metrics.recordDropped(DlqReason.LAT_LON_RANGE);

        assertThat(dropped(DlqReason.PARSE_ERROR)).isEqualTo(1.0);
        assertThat(dropped(DlqReason.LAT_LON_RANGE)).isEqualTo(2.0);
        assertThat(dropped(DlqReason.NULL_ISLAND)).isZero();
    }

    @Test
    void 제외해도_입력_건수는_따로_센다() {
        metrics.recordDropped(DlqReason.INVALID_ICAO24);

        assertThat(registry.get("processor.records.in").counter().count()).isZero();
    }

    @Test
    void 사유_라벨은_dlq_사유_이름_그대로다() {
        metrics.recordDropped(DlqReason.IMPLIED_SPEED_TOO_HIGH);

        assertThat(
                        registry.get("processor.dropped")
                                .tag("reason", "IMPLIED_SPEED_TOO_HIGH")
                                .counter()
                                .count())
                .isEqualTo(1.0);
    }

    @Test
    void 시작하면_tombstone_수와_store_크기가_0으로_등록된다() {
        assertThat(registry.get("processor.tombstones").counter().count()).isZero();
        assertThat(registry.get("processor.store.size").gauge().value()).isZero();
    }

    @Test
    void tombstone_발행을_센다() {
        metrics.recordTombstone();
        metrics.recordTombstone();

        assertThat(registry.get("processor.tombstones").counter().count()).isEqualTo(2.0);
    }

    @Test
    void 시작하면_중복과_늦은_점_수가_0으로_등록된다() {
        assertThat(registry.get("processor.duplicates").counter().count()).isZero();
        assertThat(registry.get("processor.late").counter().count()).isZero();
    }

    @Test
    void 중복과_늦은_점을_따로_센다() {
        metrics.recordDuplicate();
        metrics.recordDuplicate();
        metrics.recordLate();

        assertThat(registry.get("processor.duplicates").counter().count()).isEqualTo(2.0);
        assertThat(registry.get("processor.late").counter().count()).isEqualTo(1.0);
    }

    @Test
    void store_크기는_태스크별_값의_합이고_태스크가_닫히면_빠진다() {
        metrics.updateStoreSize("0_0", 3);
        metrics.updateStoreSize("0_1", 5);
        assertThat(registry.get("processor.store.size").gauge().value()).isEqualTo(8.0);

        metrics.updateStoreSize("0_0", 1);
        assertThat(registry.get("processor.store.size").gauge().value()).isEqualTo(6.0);

        metrics.removeStoreSize("0_1");
        assertThat(registry.get("processor.store.size").gauge().value()).isEqualTo(1.0);
    }
}
