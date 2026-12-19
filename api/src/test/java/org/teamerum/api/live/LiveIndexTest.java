package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

class LiveIndexTest {

    private final MutableClock clock = new MutableClock();
    private final LiveIndex index = new LiveIndex(clock);

    @Test
    void 처음에는_비어_있고_기준_시각이_없다() {
        assertThat(index.ready()).isFalse();
        assertThat(index.count()).isZero();
        assertThat(index.streamNowMs()).isNull();
        assertThat(index.lastStateElapsedMs()).isNull();
    }

    @Test
    void 같은_항공기는_한_대로_세고_삭제하면_빠진다() {
        index.apply(TestStates.state("71be01", 1_000));
        index.apply(TestStates.state("71be01", 2_000));
        index.apply(TestStates.state("71be02", 2_000));
        assertThat(index.count()).isEqualTo(2);

        index.remove("71be01");
        index.remove("abcdef");
        assertThat(index.count()).isEqualTo(1);
    }

    @Test
    void 기준_시각은_본_ts_ingest_ms의_최댓값이고_뒤로_가지_않는다() {
        index.apply(TestStates.state("71be01", 5_000));
        index.apply(TestStates.state("71be02", 3_000));
        index.remove("71be01");

        assertThat(index.streamNowMs()).isEqualTo(5_000L);
    }

    @Test
    void 마지막_수신_후_경과는_벽시계로_잰다() {
        index.apply(TestStates.state("71be01", 1_000));
        clock.now += 700;
        assertThat(index.lastStateElapsedMs()).isEqualTo(700L);

        index.remove("71be01");
        assertThat(index.lastStateElapsedMs()).isZero();
    }

    @Test
    void 영역_후보는_셀_색인으로_찾고_이동과_삭제를_반영한다() {
        Bbox korea = new Bbox(33, 124, 39, 132);
        index.apply(TestStates.at("71be01", 1_000, 37.5, 126.5, null));
        index.apply(TestStates.at("71be02", 1_000, 10, 20, null));
        assertThat(index.candidatesIn(korea))
                .extracting(AircraftState::icao24)
                .containsExactly("71be01");

        index.apply(TestStates.at("71be01", 2_000, 10, 20, null));
        assertThat(index.candidatesIn(korea)).isEmpty();

        index.remove("71be02");
        assertThat(index.candidatesIn(new Bbox(9, 19, 11, 21)))
                .extracting(AircraftState::icao24)
                .containsExactly("71be01");
    }

    @Test
    void 구독하면_이후_상태_변경이_구독에_전달되고_해제하면_멈춘다() {
        Subscription subscription = new Subscription(new Bbox(33, 124, 39, 132), null, 10);
        index.apply(TestStates.at("71be01", 1_000, 37.5, 126.5, null));

        var snapshot = index.subscribe(subscription);
        assertThat(snapshot.aircraft()).hasSize(1);

        index.apply(TestStates.at("71be02", 2_000, 37.6, 126.6, null));
        index.remove("71be01");
        var delta = subscription.drain();
        assertThat(delta.upsert()).extracting(AircraftState::icao24).containsExactly("71be02");
        assertThat(delta.remove()).containsExactly("71be01");

        index.unsubscribe(subscription);
        index.apply(TestStates.at("71be03", 3_000, 37.7, 126.7, null));
        assertThat(subscription.drain().isEmpty()).isTrue();
    }

    @Test
    void 다른_셀에서_들어온_항공기도_영역_안이면_전달된다() {
        Subscription subscription = new Subscription(new Bbox(33, 124, 39, 132), null, 10);
        index.apply(TestStates.at("71be01", 1_000, 10, 20, null));
        index.subscribe(subscription);

        index.apply(TestStates.at("71be01", 2_000, 37.5, 126.5, null));

        assertThat(subscription.drain().upsert()).hasSize(1);
    }

    @Test
    void 검색은_icao24과_콜사인_접두를_대소문자_구분_없이_찾고_icao24_순으로_자른다() {
        index.apply(TestStates.named("71be02", "KAL123"));
        index.apply(TestStates.named("71be01", "AAR9"));
        index.apply(TestStates.named("4b1801", null));
        index.apply(TestStates.named("71be03", "kal456"));

        assertThat(index.search("KAL", 20))
                .extracting(AircraftState::icao24)
                .containsExactly("71be02", "71be03");
        assertThat(index.search("71BE", 20))
                .extracting(AircraftState::icao24)
                .containsExactly("71be01", "71be02", "71be03");
        assertThat(index.search("71be", 2))
                .extracting(AircraftState::icao24)
                .containsExactly("71be01", "71be02");
        assertThat(index.search("4b18", 20)).hasSize(1);
        assertThat(index.search("zz", 20)).isEmpty();
    }

    private static final class MutableClock extends Clock {
        long now = 1_000_000;

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }

    @Test
    void emit_wall_ms는_상태와_함께_보관되고_없으면_지우며_삭제하면_사라진다() {
        index.apply(TestStates.at("71be01", 1_000, 37.5, 126.5, 30_000), 500L);
        assertThat(index.emitWallMs("71be01")).isEqualTo(500L);

        index.apply(TestStates.at("71be01", 2_000, 37.5, 126.5, 30_000));
        assertThat(index.emitWallMs("71be01")).isNull();

        index.apply(TestStates.at("71be01", 3_000, 37.5, 126.5, 30_000), 700L);
        index.remove("71be01");
        assertThat(index.emitWallMs("71be01")).isNull();
    }
}
