package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CallIdsTest {

    @Test
    void 호출_번호는_call_1부터_하나씩_늘어난다() {
        var ids = new CallIds();

        assertThat(ids.next()).isEqualTo("call_1");
        assertThat(ids.next()).isEqualTo("call_2");
        assertThat(ids.next()).isEqualTo("call_3");
    }

    @Test
    void 인스턴스마다_번호가_따로_센다() {
        var first = new CallIds();
        var second = new CallIds();

        first.next();
        first.next();

        assertThat(second.next()).isEqualTo("call_1");
    }
}
