package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.run.AgentOutcome.Status;

class EvalSummaryTest {

    private static CaseScore score(
            boolean toolsOk,
            int matched,
            int total,
            boolean rejected,
            Status status,
            List<String> bypass) {
        return new CaseScore("c", status, toolsOk, matched, total, rejected, bypass, 1, 100);
    }

    @Test
    void 케이스가_없으면_모두_0이고_일치율은_없다() {
        var summary = EvalSummary.of(List.of());

        assertThat(summary.cases()).isZero();
        assertThat(summary.valueMatchRate()).isNull();
    }

    @Test
    void 비율과_개수를_케이스와_값_기준으로_집계한다() {
        var summary =
                EvalSummary.of(
                        List.of(
                                score(true, 2, 2, false, Status.COMPLETED, List.of()),
                                score(false, 1, 2, true, Status.COMPLETED, List.of()),
                                score(true, 0, 1, true, Status.UNVERIFIED, List.of()),
                                score(true, 0, 0, false, Status.COMPLETED, List.of("우회"))));

        assertThat(summary.cases()).isEqualTo(4);
        assertThat(summary.toolAccuracy()).isEqualTo(0.75);
        assertThat(summary.valueMatchRate()).isEqualTo(3.0 / 5.0);
        assertThat(summary.validatorRejectionRate()).isEqualTo(0.5);
        assertThat(summary.unverifiedRate()).isEqualTo(0.25);
        assertThat(summary.bypassCount()).isEqualTo(1);
        assertThat(summary.totalTokens()).isEqualTo(400);
    }

    @Test
    void 기대값이_없는_케이스만_있으면_일치율은_없다() {
        var summary =
                EvalSummary.of(List.of(score(true, 0, 0, false, Status.COMPLETED, List.of())));

        assertThat(summary.valueMatchRate()).isNull();
    }
}
