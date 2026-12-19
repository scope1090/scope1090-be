package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

class AircraftToolsTest {

    private final LiveIndex index = new LiveIndex(Clock.systemUTC());
    private final FakeReader reader = new FakeReader();
    private final AircraftTools tools = new AircraftTools(index, reader);

    @Test
    void 영역_조회는_영역_안_항공기와_기준_시각을_돌려준다() {
        add(TestStates.at("71be01", 10_000, 37.5, 126.5, 30_000));
        add(TestStates.at("71be02", 10_000, 50.0, 10.0, 30_000));
        ready();

        var result = tools.getAircraftInArea("call_1", 37.0, 38.0, 126.0, 127.0, null);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.callId()).isEqualTo("call_1");
        assertThat(result.data().streamNowMs()).isEqualTo(10_000L);
        assertThat(result.data().aircraft())
                .extracting(view -> view.state().icao24())
                .containsExactly("71be01");
    }

    @Test
    void 영역_조회는_최소_고도_이상만_돌려준다() {
        add(TestStates.at("71be01", 10_000, 37.5, 126.5, 30_000));
        add(TestStates.at("71be02", 10_000, 37.6, 126.6, 5_000));
        ready();

        var result = tools.getAircraftInArea("call_1", 37.0, 38.0, 126.0, 127.0, 20_000);

        assertThat(result.data().aircraft())
                .extracting(view -> view.state().icao24())
                .containsExactly("71be01");
    }

    @Test
    void 영역_조회는_50건까지만_돌려주고_잘렸음을_표시한다() {
        for (int i = 0; i < 60; i++) {
            add(TestStates.at(String.format("71be%02x", i), 10_000, 37.5, 126.5, 30_000));
        }
        ready();

        var result = tools.getAircraftInArea("call_1", 37.0, 38.0, 126.0, 127.0, null);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.data().aircraft()).hasSize(50);
        assertThat(result.data().truncated()).isTrue();
    }

    @Test
    void 영역에_항공기가_없으면_no_data이다() {
        add(TestStates.at("71be01", 10_000, 50.0, 10.0, 30_000));
        ready();

        var result = tools.getAircraftInArea("call_1", 37.0, 38.0, 126.0, 127.0, null);

        assertThat(result.status()).isEqualTo(ToolStatus.NO_DATA);
        assertThat(result.data()).isNull();
    }

    @Test
    void 영역_입력이_잘못되면_invalid_input이다() {
        ready();

        var result = tools.getAircraftInArea("call_1", 38.0, 37.0, 126.0, 127.0, null);

        assertThat(result.status()).isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(result.message()).isNotBlank();
    }

    @Test
    void 인덱스가_준비되지_않았으면_unavailable이다() {
        var result = tools.getAircraftInArea("call_1", 37.0, 38.0, 126.0, 127.0, null);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    @Test
    void 저장소_장애면_unavailable이다() {
        add(TestStates.at("71be01", 10_000, 37.5, 126.5, 30_000));
        ready();
        reader.failing = true;

        var result = tools.getAircraftInArea("call_1", 37.0, 38.0, 126.0, 127.0, null);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    @Test
    void 검색은_콜사인이나_icao24_앞부분이_맞는_항공기를_돌려준다() {
        add(TestStates.named("71be01", "KAL123"));
        add(TestStates.named("71be02", "AAR456"));
        ready();

        var byCallsign = tools.searchAircraft("call_1", "kal");
        var byIcao24 = tools.searchAircraft("call_2", "71be0");

        assertThat(byCallsign.status()).isEqualTo(ToolStatus.OK);
        assertThat(byCallsign.data().aircraft())
                .extracting(view -> view.state().icao24())
                .containsExactly("71be01");
        assertThat(byIcao24.data().count()).isEqualTo(2);
    }

    @Test
    void 검색은_20건까지만_돌려준다() {
        for (int i = 0; i < 30; i++) {
            add(TestStates.named(String.format("71be%02x", i), "KAL" + i));
        }
        ready();

        var result = tools.searchAircraft("call_1", "KAL");

        assertThat(result.data().aircraft()).hasSize(20);
    }

    @Test
    void 검색_결과가_없으면_no_data이고_검색어가_짧으면_invalid_input이다() {
        add(TestStates.named("71be01", "KAL123"));
        ready();

        assertThat(tools.searchAircraft("call_1", "ZZ").status()).isEqualTo(ToolStatus.NO_DATA);
        assertThat(tools.searchAircraft("call_2", "K").status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
    }

    @Test
    void 검색은_인덱스가_준비되지_않았으면_unavailable이다() {
        assertThat(tools.searchAircraft("call_1", "KAL").status())
                .isEqualTo(ToolStatus.UNAVAILABLE);
    }

    @Test
    void 상세_조회는_상태와_나이_품질을_돌려준다() {
        add(TestStates.at("71be01", 10_000, 37.5, 126.5, 30_000));
        add(TestStates.at("71be02", 14_000, 37.5, 126.5, 30_000));
        ready();

        var result = tools.getAircraftDetail("call_1", "71be01");

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.data().state().icao24()).isEqualTo("71be01");
        assertThat(result.data().ageSec()).isEqualTo(4L);
        assertThat(result.data().quality()).isNotNull();
    }

    @Test
    void 상세_조회는_없는_항공기면_no_data이고_형식이_틀리면_invalid_input이다() {
        add(TestStates.at("71be02", 10_000, 37.5, 126.5, 30_000));
        ready();

        assertThat(tools.getAircraftDetail("call_1", "71be01").status())
                .isEqualTo(ToolStatus.NO_DATA);
        assertThat(tools.getAircraftDetail("call_2", "XYZ").status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
    }

    @Test
    void 상세_조회는_인덱스_미준비나_저장소_장애면_unavailable이다() {
        add(TestStates.at("71be01", 10_000, 37.5, 126.5, 30_000));

        assertThat(tools.getAircraftDetail("call_1", "71be01").status())
                .isEqualTo(ToolStatus.UNAVAILABLE);

        ready();
        reader.failing = true;

        assertThat(tools.getAircraftDetail("call_2", "71be01").status())
                .isEqualTo(ToolStatus.UNAVAILABLE);
    }

    private void add(AircraftState state) {
        index.apply(state);
        reader.states.add(state);
    }

    private void ready() {
        index.markReady();
    }

    private static final class FakeReader implements AircraftReader {

        final List<AircraftState> states = new ArrayList<>();
        boolean failing;

        @Override
        public Optional<AircraftState> find(String icao24) {
            check();
            return states.stream().filter(state -> state.icao24().equals(icao24)).findFirst();
        }

        @Override
        public List<AircraftState> findIn(Bbox bbox) {
            check();
            return List.copyOf(states);
        }

        private void check() {
            if (failing) {
                throw new AircraftStoreUnavailableException(new RuntimeException("down"));
            }
        }
    }
}
