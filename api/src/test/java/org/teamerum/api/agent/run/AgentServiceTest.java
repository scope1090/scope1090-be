package org.teamerum.api.agent.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentOutcome.Status;

class AgentServiceTest {

    private final TestClock clock = new TestClock();
    private final List<String> runs = new ArrayList<>();
    private Status nextStatus = Status.COMPLETED;

    private final AgentRunner runner =
            question -> {
                runs.add(question);
                return new AgentOutcome(nextStatus, "답:" + question, List.of(), new Usage(1, 1));
            };

    @Test
    void 처음_질문은_실행하고_결과를_돌려준다() {
        var service = service(20);

        var reply = service.ask("질문");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(reply.cached()).isFalse();
        assertThat(reply.outcome().text()).isEqualTo("답:질문");
        assertThat(runs).containsExactly("질문");
    }

    @Test
    void 같은_질문을_다시_하면_실행하지_않고_캐시를_돌려준다() {
        var service = service(20);
        service.ask("질문");

        var reply = service.ask("  질문 ");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(reply.cached()).isTrue();
        assertThat(reply.outcome().text()).isEqualTo("답:질문");
        assertThat(runs).hasSize(1);
    }

    @Test
    void 완료되지_않은_결과는_캐시하지_않는다() {
        var service = service(20);
        nextStatus = Status.TIMEOUT;
        service.ask("질문");

        service.ask("질문");

        assertThat(runs).hasSize(2);
    }

    @Test
    void 상한을_넘으면_실행하지_않고_rate_limited로_답한다() {
        var service = service(2);
        service.ask("하나");
        service.ask("둘");

        var reply = service.ask("셋");

        assertThat(reply.status()).isEqualTo(AgentReply.Status.RATE_LIMITED);
        assertThat(reply.outcome()).isNull();
        assertThat(runs).containsExactly("하나", "둘");
    }

    @Test
    void 캐시에_걸린_요청은_상한을_소모하지_않는다() {
        var service = service(1);
        service.ask("하나");

        var cached = service.ask("하나");
        var limited = service.ask("둘");

        assertThat(cached.status()).isEqualTo(AgentReply.Status.ANSWERED);
        assertThat(limited.status()).isEqualTo(AgentReply.Status.RATE_LIMITED);
    }

    @Test
    void 상한은_시간이_지나면_풀린다() {
        var service = service(1);
        service.ask("하나");
        assertThat(service.ask("둘").status()).isEqualTo(AgentReply.Status.RATE_LIMITED);

        clock.advance(60_000);

        assertThat(service.ask("둘").status()).isEqualTo(AgentReply.Status.ANSWERED);
    }

    private AgentService service(int limit) {
        return new AgentService(
                runner,
                new SlidingWindowLimiter(clock, limit, 60_000),
                new QuestionCache(clock, 60_000, 100));
    }
}
