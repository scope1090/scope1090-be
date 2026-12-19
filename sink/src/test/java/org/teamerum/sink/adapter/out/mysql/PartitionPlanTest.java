package org.teamerum.sink.adapter.out.mysql;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PartitionPlanTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    @Test
    void 이름과_상한은_UTC_하루_단위다() {
        LocalDate day = LocalDate.of(2026, 12, 21);

        assertThat(PartitionPlan.name(day)).isEqualTo("p20261221");
        assertThat(PartitionPlan.lessThanMs(day)).isEqualTo(1_797_897_600_000L);
    }

    @Test
    void 오늘부터_앞으로_n일치가_되도록_마지막_파티션_다음날부터_추가한다() {
        PartitionPlan plan =
                PartitionPlan.of(TODAY, 7, 30, List.of("p20261220", "p20261221", "pmax"));

        assertThat(plan.add())
                .containsExactly(
                        LocalDate.of(2026, 12, 22),
                        LocalDate.of(2026, 12, 23),
                        LocalDate.of(2026, 12, 24),
                        LocalDate.of(2026, 12, 25),
                        LocalDate.of(2026, 12, 26));
        assertThat(plan.drop()).isEmpty();
    }

    @Test
    void 이미_충분하면_추가하지_않는다() {
        PartitionPlan plan = PartitionPlan.of(TODAY, 1, 30, List.of("p20261220", "pmax"));

        assertThat(plan.add()).isEmpty();
    }

    @Test
    void 파티션이_pmax뿐이면_오늘부터_추가한다() {
        PartitionPlan plan = PartitionPlan.of(TODAY, 1, 30, List.of("pmax"));

        assertThat(plan.add()).containsExactly(TODAY, TODAY.plusDays(1));
    }

    @Test
    void 보존_기간이_지난_파티션만_삭제하고_pmax는_남긴다() {
        PartitionPlan plan =
                PartitionPlan.of(
                        TODAY,
                        7,
                        30,
                        List.of("p20261118", "p20261119", "p20261220", "p20261226", "pmax"));

        assertThat(plan.drop()).containsExactly("p20261118");
    }
}
