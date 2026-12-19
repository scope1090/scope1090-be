package org.teamerum.api.agent.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.Usage;

class QuestionCacheTest {

    private final TestClock clock = new TestClock();
    private final QuestionCache cache = new QuestionCache(clock, 60_000, 100);

    @Test
    void 없는_질문은_비어_있다() {
        assertThat(cache.get("질문")).isEmpty();
    }

    @Test
    void 저장한_질문은_같은_결과를_돌려준다() {
        var outcome = outcome("답");
        cache.put("질문", outcome);

        assertThat(cache.get("질문")).containsSame(outcome);
    }

    @Test
    void 공백과_영문_대소문자_차이는_같은_질문으로_본다() {
        var outcome = outcome("답");
        cache.put("  KAL123  위치  알려줘 ", outcome);

        assertThat(cache.get("kal123 위치 알려줘")).containsSame(outcome);
        assertThat(cache.get("KAL123 고도 알려줘")).isEmpty();
    }

    @Test
    void 보관_시간이_지나면_사라진다() {
        cache.put("질문", outcome("답"));

        clock.advance(59_999);
        assertThat(cache.get("질문")).isPresent();

        clock.advance(1);
        assertThat(cache.get("질문")).isEmpty();
    }

    @Test
    void 같은_질문을_다시_저장하면_보관_시간이_새로_시작된다() {
        cache.put("질문", outcome("처음"));
        clock.advance(40_000);
        var second = outcome("다시");
        cache.put("질문", second);

        clock.advance(40_000);

        assertThat(cache.get("질문")).containsSame(second);
    }

    @Test
    void 최대_개수를_넘으면_가장_오래된_것부터_지운다() {
        var small = new QuestionCache(clock, 60_000, 2);
        small.put("a", outcome("1"));
        small.put("b", outcome("2"));
        small.put("c", outcome("3"));

        assertThat(small.get("a")).isEmpty();
        assertThat(small.get("b")).isPresent();
        assertThat(small.get("c")).isPresent();
    }

    private static AgentOutcome outcome(String text) {
        return new AgentOutcome(AgentOutcome.Status.COMPLETED, text, List.of(), new Usage(1, 1));
    }
}
