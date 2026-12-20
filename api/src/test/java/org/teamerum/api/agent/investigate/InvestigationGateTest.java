package org.teamerum.api.agent.investigate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.investigate.InvestigationGate.Decision;

class InvestigationGateTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long TEN_MIN = 600_000L;

    private final Clock clock = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC);
    private final InvestigationCooldown cooldown = new InvestigationCooldown(clock, TEN_MIN, 100);
    private final InvestigationGate gate = new InvestigationGate(clock, TEN_MIN, cooldown);

    @Test
    void 지원하는_최근_이벤트는_조사한다() {
        assertThat(gate.check("RAPID_DESCENT", "71be01", NOW - 1_000)).isEqualTo(Decision.PROCEED);
        assertThat(gate.check("EMERGENCY_SQUAWK", "71be02", NOW)).isEqualTo(Decision.PROCEED);
        assertThat(gate.check("SIGNAL_LOST", "71be03", NOW)).isEqualTo(Decision.PROCEED);
    }

    @Test
    void 조사하지_않는_유형은_건너뛴다() {
        assertThat(gate.check("TAKEOFF", "71be01", NOW)).isEqualTo(Decision.UNSUPPORTED);
        assertThat(gate.check("LANDING", "71be01", NOW)).isEqualTo(Decision.UNSUPPORTED);
    }

    @Test
    void 발행된_지_오래된_이벤트는_건너뛴다() {
        assertThat(gate.check("RAPID_DESCENT", "71be01", NOW - TEN_MIN - 1))
                .isEqualTo(Decision.STALE);
    }

    @Test
    void 정확히_최대_나이인_이벤트는_조사한다() {
        assertThat(gate.check("RAPID_DESCENT", "71be01", NOW - TEN_MIN))
                .isEqualTo(Decision.PROCEED);
    }

    @Test
    void 같은_항공기의_두번째_이벤트는_쿨다운으로_건너뛴다() {
        gate.check("RAPID_DESCENT", "71be01", NOW);

        assertThat(gate.check("SIGNAL_LOST", "71be01", NOW)).isEqualTo(Decision.COOLDOWN);
        assertThat(gate.check("SIGNAL_LOST", "71be02", NOW)).isEqualTo(Decision.PROCEED);
    }

    @Test
    void 건너뛴_이벤트는_쿨다운을_쓰지_않는다() {
        gate.check("TAKEOFF", "71be01", NOW);
        gate.check("RAPID_DESCENT", "71be01", NOW - TEN_MIN - 1);

        assertThat(gate.check("RAPID_DESCENT", "71be01", NOW)).isEqualTo(Decision.PROCEED);
    }

    @Test
    void 최대_나이는_양수여야_한다() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new InvestigationGate(clock, 0, cooldown));
    }
}
