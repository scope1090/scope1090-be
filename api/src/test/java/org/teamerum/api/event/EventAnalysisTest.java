package org.teamerum.api.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

class EventAnalysisTest {

    private static final JsonNode CLAIMS = Json.mapper().createArrayNode();

    @Test
    void 토큰_수는_없어도_만들_수_있다() {
        EventAnalysis analysis =
                new EventAnalysis("ev-1", "요약", CLAIMS, "m", null, null, AnalysisStatus.ERROR, 1L);

        assertThat(analysis.tokensIn()).isNull();
        assertThat(analysis.tokensOut()).isNull();
    }

    @Test
    void 필수값이_없으면_만들_수_없다() {
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new EventAnalysis(null, "요약", CLAIMS, "m", 1, 1, AnalysisStatus.OK, 1L));
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new EventAnalysis("ev-1", null, CLAIMS, "m", 1, 1, AnalysisStatus.OK, 1L));
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new EventAnalysis("ev-1", "요약", null, "m", 1, 1, AnalysisStatus.OK, 1L));
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new EventAnalysis("ev-1", "요약", CLAIMS, null, 1, 1, AnalysisStatus.OK, 1L));
        assertThatNullPointerException()
                .isThrownBy(() -> new EventAnalysis("ev-1", "요약", CLAIMS, "m", 1, 1, null, 1L));
    }
}
