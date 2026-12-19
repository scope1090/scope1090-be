package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

class SubscriptionTest {

    private static final Bbox KOREA = new Bbox(33, 124, 39, 132);

    private static AircraftState inKorea(String icao24, long ts, Integer alt) {
        return TestStates.at(icao24, ts, 37.5, 126.5, alt);
    }

    private static AircraftState outside(String icao24, long ts) {
        return TestStates.at(icao24, ts, 10, 20, null);
    }

    @Test
    void 스냅샷은_영역과_고도로_거르고_icao24_사전순으로_고른다() {
        var subscription = new Subscription(KOREA, 10_000, 2);

        var snapshot =
                subscription.open(
                        List.of(
                                inKorea("71be03", 1, 30_000),
                                inKorea("71be01", 1, 20_000),
                                inKorea("71be02", 1, 30_000),
                                inKorea("71be04", 1, 5_000),
                                inKorea("71be05", 1, null),
                                outside("71be06", 1)));

        assertThat(snapshot.aircraft())
                .extracting(AircraftState::icao24)
                .containsExactly("71be01", "71be02");
        assertThat(snapshot.truncated()).isTrue();
    }

    @Test
    void 상한_이하면_truncated가_아니다() {
        var snapshot =
                new Subscription(KOREA, null, 2)
                        .open(List.of(inKorea("71be01", 1, null), inKorea("71be02", 1, null)));

        assertThat(snapshot.truncated()).isFalse();
    }

    @Test
    void 구독_직후에는_보낼_변경이_없다() {
        var subscription = new Subscription(KOREA, null, 10);
        subscription.open(List.of(inKorea("71be01", 1, null)));

        assertThat(subscription.drain().isEmpty()).isTrue();
    }

    @Test
    void 영역_안_갱신은_같은_항공기의_마지막_값만_남긴다() {
        var subscription = new Subscription(KOREA, null, 10);
        subscription.open(List.of());
        subscription.onUpsert(inKorea("71be01", 1, null));
        subscription.onUpsert(inKorea("71be01", 2, null));

        var delta = subscription.drain();

        assertThat(delta.upsert()).extracting(AircraftState::tsIngestMs).containsExactly(2L);
        assertThat(delta.remove()).isEmpty();
        assertThat(subscription.drain().isEmpty()).isTrue();
    }

    @Test
    void 보이던_항공기가_영역_밖으로_나가면_remove가_된다() {
        var subscription = new Subscription(KOREA, null, 10);
        subscription.open(List.of(inKorea("71be01", 1, null)));

        subscription.onUpsert(TestStates.at("71be01", 2, 10, 20, null));

        var delta = subscription.drain();
        assertThat(delta.upsert()).isEmpty();
        assertThat(delta.remove()).containsExactly("71be01");
    }

    @Test
    void 보인_적_없는_항공기의_영역_밖_갱신과_삭제는_무시한다() {
        var subscription = new Subscription(KOREA, null, 10);
        subscription.open(List.of());

        subscription.onUpsert(outside("71be01", 1));
        subscription.onRemove("71be01");

        assertThat(subscription.drain().isEmpty()).isTrue();
    }

    @Test
    void 고도가_조건에서_벗어나거나_없어지면_remove가_된다() {
        var subscription = new Subscription(KOREA, 10_000, 10);
        subscription.open(List.of(inKorea("71be01", 1, 20_000), inKorea("71be02", 1, 20_000)));

        subscription.onUpsert(inKorea("71be01", 2, 5_000));
        subscription.onUpsert(inKorea("71be02", 2, null));

        assertThat(subscription.drain().remove()).containsExactly("71be01", "71be02");
    }

    @Test
    void tombstone은_보이던_항공기만_remove로_보낸다() {
        var subscription = new Subscription(KOREA, null, 10);
        subscription.open(List.of(inKorea("71be01", 1, null)));

        subscription.onRemove("71be01");
        subscription.onRemove("71be01");

        assertThat(subscription.drain().remove()).containsExactly("71be01");
    }

    @Test
    void 삭제_뒤_다시_나타나면_마지막_값인_upsert만_남는다() {
        var subscription = new Subscription(KOREA, null, 10);
        subscription.open(List.of(inKorea("71be01", 1, null)));

        subscription.onRemove("71be01");
        subscription.onUpsert(inKorea("71be01", 3, null));

        var delta = subscription.drain();
        assertThat(delta.upsert()).hasSize(1);
        assertThat(delta.remove()).isEmpty();
    }

    @Test
    void 상한에_도달하면_새_항공기는_추가하지_않고_보이는_항공기_갱신은_계속_보낸다() {
        var subscription = new Subscription(KOREA, null, 1);
        subscription.open(List.of(inKorea("71be01", 1, null)));

        subscription.onUpsert(inKorea("71be02", 2, null));
        subscription.onUpsert(inKorea("71be01", 3, null));

        var delta = subscription.drain();
        assertThat(delta.upsert()).extracting(AircraftState::icao24).containsExactly("71be01");
    }

    @Test
    void 자리가_나면_다음_갱신에서_새_항공기가_추가된다() {
        var subscription = new Subscription(KOREA, null, 1);
        subscription.open(List.of(inKorea("71be01", 1, null)));
        subscription.onRemove("71be01");
        subscription.drain();

        subscription.onUpsert(inKorea("71be02", 4, null));

        assertThat(subscription.drain().upsert())
                .extracting(AircraftState::icao24)
                .containsExactly("71be02");
    }
}
