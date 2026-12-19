package org.teamerum.processor.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.teamerum.common.model.EventType;

class GroundTransitionTest {

    @Test
    void 지상에서_공중으로_바뀌면_이륙이다() {
        assertThat(GroundTransition.detect(true, false)).contains(EventType.TAKEOFF);
    }

    @Test
    void 공중에서_지상으로_바뀌면_착륙이다() {
        assertThat(GroundTransition.detect(false, true)).contains(EventType.LANDING);
    }

    @Test
    void 상태가_그대로면_이벤트가_없다() {
        assertThat(GroundTransition.detect(true, true)).isEqualTo(Optional.empty());
        assertThat(GroundTransition.detect(false, false)).isEqualTo(Optional.empty());
    }

    @Test
    void 직전_값이_없으면_전환으로_보지_않는다() {
        assertThat(GroundTransition.detect(null, true)).isEqualTo(Optional.empty());
        assertThat(GroundTransition.detect(null, false)).isEqualTo(Optional.empty());
    }

    @Test
    void 현재_값이_없으면_전환으로_보지_않는다() {
        assertThat(GroundTransition.detect(true, null)).isEqualTo(Optional.empty());
        assertThat(GroundTransition.detect(false, null)).isEqualTo(Optional.empty());
    }

    @Test
    void 둘_다_없으면_이벤트가_없다() {
        assertThat(GroundTransition.detect(null, null)).isEqualTo(Optional.empty());
    }
}
