package org.teamerum.common.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

class AircraftStateTest {
    private static AircraftReport report() {
        return AircraftReport.builder()
                .icao24("71be12")
                .callsign("KAL123")
                .lat(37.4602)
                .lon(126.4407)
                .altBaroFt(12000)
                .gsKt(280.5)
                .onGround(false)
                .tsEventMs(1765595000000L)
                .tsIngestMs(1765595003000L)
                .source(AircraftReport.SOURCE_ADSB_FI)
                .build();
    }

    private static AircraftState sample() {
        return AircraftState.of(
                report(), 1765594000000L, Phase.CLIMB, List.of(StateFlag.POS_RESET));
    }

    @Test
    void of는_위치_보고의_필드를_그대로_복사한다() {
        AircraftState state = sample();
        assertThat(state.icao24()).isEqualTo("71be12");
        assertThat(state.callsign()).isEqualTo("KAL123");
        assertThat(state.lat()).isEqualTo(37.4602);
        assertThat(state.altBaroFt()).isEqualTo(12000);
        assertThat(state.tsEventMs()).isEqualTo(1765595000000L);
        assertThat(state.source()).isEqualTo("adsb_fi");
        assertThat(state.schemaVersion()).isEqualTo(1);
    }

    @Test
    void 파생_필드는_JSON에_snake_case로_나온다() {
        JsonNode tree = Json.mapper().readTree(Json.toJson(sample()));
        assertThat(tree.get("first_seen_ms").longValue()).isEqualTo(1765594000000L);
        assertThat(tree.get("phase").textValue()).isEqualTo("CLIMB");
        assertThat(tree.get("flags").size()).isEqualTo(1);
        assertThat(tree.get("flags").get(0).textValue()).isEqualTo("POS_RESET");
    }

    @Test
    void late가_null이면_JSON에_키가_없다() {
        JsonNode tree = Json.mapper().readTree(Json.toJson(sample()));
        assertThat(tree.has("late")).isFalse();
    }

    @Test
    void withLate는_late만_바꾼_복사본을_만든다() {
        AircraftState original = sample();
        AircraftState late = original.withLate(true);
        assertThat(late.late()).isTrue();
        assertThat(original.late()).isNull();
        assertThat(late.icao24()).isEqualTo(original.icao24());
        JsonNode tree = Json.mapper().readTree(Json.toJson(late));
        assertThat(tree.get("late").booleanValue()).isTrue();
    }

    @Test
    void 직렬화했다_읽으면_같은_값이다() {
        AircraftState original = sample().withLate(false);
        AircraftState copy = Json.fromJson(Json.toJson(original), AircraftState.class);
        assertThat(copy).isEqualTo(original);
    }

    @Test
    void phase가_null이면_UNKNOWN이고_flags가_null이면_빈_목록이다() {
        AircraftState state = AircraftState.of(report(), 1L, null, null);
        assertThat(state.phase()).isEqualTo(Phase.UNKNOWN);
        assertThat(state.flags()).isEmpty();
        JsonNode tree = Json.mapper().readTree(Json.toJson(state));
        assertThat(tree.get("flags").size()).isZero();
    }

    @Test
    void flags는_복사되어_원본_목록을_바꿔도_영향이_없다() {
        List<StateFlag> source = new ArrayList<>(List.of(StateFlag.ALT_SUSPECT));
        AircraftState state = AircraftState.of(report(), 1L, Phase.LEVEL, source);
        source.add(StateFlag.SPEED_SUSPECT);
        assertThat(state.flags()).containsExactly(StateFlag.ALT_SUSPECT);
        assertThatThrownBy(() -> state.flags().add(StateFlag.POS_RESET))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
