package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.teamerum.processor.domain.IdentityCarry.Result;

class IdentityCarryTest {

    private static final long T0 = 1_700_000_000_000L;
    private static final long CARRY_MS = 600_000L;

    private final IdentityCarry carry = new IdentityCarry(CARRY_MS);

    private static TrackContext.Builder previous() {
        return TrackContext.builder()
                .lastTsEventMs(T0)
                .lastCallsign("KAL123")
                .lastCallsignTsMs(T0)
                .lastRegistration("HL7777");
    }

    @Test
    void 입력에_편명이_있으면_그대로_쓰고_저장값을_갱신한다() {
        Result result = carry.apply(previous().build(), "AAR456", null, T0 + 5000);

        assertThat(result.callsign()).isEqualTo("AAR456");
        assertThat(result.lastCallsign()).isEqualTo("AAR456");
        assertThat(result.lastCallsignTsMs()).isEqualTo(T0 + 5000);
    }

    @Test
    void 편명이_없으면_한도_안의_직전_편명을_채우고_시각은_갱신하지_않는다() {
        Result result = carry.apply(previous().build(), null, null, T0 + 60_000);

        assertThat(result.callsign()).isEqualTo("KAL123");
        assertThat(result.lastCallsign()).isEqualTo("KAL123");
        assertThat(result.lastCallsignTsMs()).isEqualTo(T0);
    }

    @Test
    void 마지막_편명_시각과의_차이가_정확히_한도이면_채운다() {
        Result result = carry.apply(previous().build(), null, null, T0 + CARRY_MS);

        assertThat(result.callsign()).isEqualTo("KAL123");
    }

    @Test
    void 차이가_한도를_1ms_넘으면_채우지_않지만_저장값은_남긴다() {
        Result result = carry.apply(previous().build(), null, null, T0 + CARRY_MS + 1);

        assertThat(result.callsign()).isNull();
        assertThat(result.lastCallsign()).isEqualTo("KAL123");
        assertThat(result.lastCallsignTsMs()).isEqualTo(T0);
    }

    @Test
    void 한도를_넘은_뒤_새_편명이_오면_다시_갱신한다() {
        Result result = carry.apply(previous().build(), "AAR456", null, T0 + CARRY_MS + 1);

        assertThat(result.callsign()).isEqualTo("AAR456");
        assertThat(result.lastCallsign()).isEqualTo("AAR456");
        assertThat(result.lastCallsignTsMs()).isEqualTo(T0 + CARRY_MS + 1);
    }

    @Test
    void 빈_문자열이나_공백_편명은_없는_것으로_본다() {
        Result empty = carry.apply(previous().build(), "", null, T0 + 1000);
        Result blank = carry.apply(previous().build(), "   ", null, T0 + 1000);

        assertThat(empty.callsign()).isEqualTo("KAL123");
        assertThat(blank.callsign()).isEqualTo("KAL123");
        assertThat(empty.lastCallsignTsMs()).isEqualTo(T0);
    }

    @Test
    void 직전_편명이_없으면_편명은_없는_채로_둔다() {
        TrackContext noCallsign = TrackContext.builder().lastTsEventMs(T0).build();

        Result result = carry.apply(noCallsign, null, null, T0 + 1000);

        assertThat(result.callsign()).isNull();
        assertThat(result.lastCallsign()).isNull();
        assertThat(result.lastCallsignTsMs()).isNull();
    }

    @Test
    void 등록번호가_있으면_갱신하고_없으면_시간_제한_없이_직전_값을_채운다() {
        Result given = carry.apply(previous().build(), null, "HL8888", T0 + 1000);
        Result carried = carry.apply(previous().build(), null, null, T0 + 10 * CARRY_MS);

        assertThat(given.registration()).isEqualTo("HL8888");
        assertThat(given.lastRegistration()).isEqualTo("HL8888");
        assertThat(carried.registration()).isEqualTo("HL7777");
        assertThat(carried.lastRegistration()).isEqualTo("HL7777");
    }

    @Test
    void 편명과_등록번호는_서로_독립이다() {
        Result result = carry.apply(previous().build(), "AAR456", null, T0 + 1000);

        assertThat(result.callsign()).isEqualTo("AAR456");
        assertThat(result.registration()).isEqualTo("HL7777");
    }

    @Test
    void 첫_점이면_입력값만_저장한다() {
        Result result = carry.apply(null, "KAL123", "HL7777", T0);

        assertThat(result.callsign()).isEqualTo("KAL123");
        assertThat(result.registration()).isEqualTo("HL7777");
        assertThat(result.lastCallsign()).isEqualTo("KAL123");
        assertThat(result.lastCallsignTsMs()).isEqualTo(T0);
        assertThat(result.lastRegistration()).isEqualTo("HL7777");
    }

    @Test
    void 첫_점에_값이_없으면_모두_비어_있다() {
        Result result = carry.apply(null, null, null, T0);

        assertThat(result.callsign()).isNull();
        assertThat(result.registration()).isNull();
        assertThat(result.lastCallsign()).isNull();
        assertThat(result.lastCallsignTsMs()).isNull();
        assertThat(result.lastRegistration()).isNull();
    }

    @Test
    void 한도가_0_이하이면_거부한다() {
        assertThatThrownBy(() -> new IdentityCarry(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdentityCarry(-1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 보관된_편명은_마지막_점_시각과의_차이가_한도_이내이면_돌려준다() {
        TrackContext ctx = previous().lastTsEventMs(T0 + CARRY_MS).lastCallsignTsMs(T0).build();

        assertThat(carry.carriedCallsign(ctx)).isEqualTo("KAL123");
    }

    @Test
    void 보관된_편명은_한도를_1ms_넘으면_돌려주지_않는다() {
        TrackContext ctx = previous().lastTsEventMs(T0 + CARRY_MS + 1).lastCallsignTsMs(T0).build();

        assertThat(carry.carriedCallsign(ctx)).isNull();
    }

    @Test
    void 보관된_편명이_없으면_null이다() {
        assertThat(carry.carriedCallsign(previous().lastCallsign(null).build())).isNull();
        assertThat(carry.carriedCallsign(previous().lastCallsignTsMs(null).build())).isNull();
    }
}
