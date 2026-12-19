package org.teamerum.api.agent.validate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AgentAnswerParserTest {

    private static final String FULL =
            """
            {
              "answer": "KAL123은 고도 12000ft입니다.",
              "claims": [
                {"field": "alt_baro_ft", "value": 12000, "source_call_id": "call_2"},
                {"field": "callsign", "value": "KAL123", "source_call_id": "call_2"}
              ],
              "facts_as_of_stream_ms": 1765595003000,
              "confidence_note": "3초 전 기준",
              "tool_calls": ["call_1", "call_2"]
            }
            """;

    @Test
    void 정상_응답을_모든_필드로_변환한다() {
        AgentAnswer answer = AgentAnswerParser.parse(FULL);

        assertThat(answer.answer()).isEqualTo("KAL123은 고도 12000ft입니다.");
        assertThat(answer.claims()).hasSize(2);
        assertThat(answer.claims().get(0).field()).isEqualTo("alt_baro_ft");
        assertThat(((Number) answer.claims().get(0).value()).intValue()).isEqualTo(12000);
        assertThat(answer.claims().get(0).sourceCallId()).isEqualTo("call_2");
        assertThat(answer.claims().get(1).value()).isEqualTo("KAL123");
        assertThat(answer.factsAsOfStreamMs()).isEqualTo(1765595003000L);
        assertThat(answer.confidenceNote()).isEqualTo("3초 전 기준");
        assertThat(answer.toolCalls()).containsExactly("call_1", "call_2");
    }

    @Test
    void 코드펜스로_감싼_JSON도_읽는다() {
        AgentAnswer answer = AgentAnswerParser.parse("```json\n" + FULL + "\n```");

        assertThat(answer.claims()).hasSize(2);
    }

    @Test
    void JSON_앞뒤의_설명문은_무시한다() {
        AgentAnswer answer = AgentAnswerParser.parse("결과입니다.\n" + FULL + "\n이상입니다.");

        assertThat(answer.answer()).startsWith("KAL123");
    }

    @Test
    void 선택_필드가_없으면_기본값을_쓴다() {
        AgentAnswer answer = AgentAnswerParser.parse("{\"answer\":\"데이터가 없습니다\",\"claims\":[]}");

        assertThat(answer.claims()).isEmpty();
        assertThat(answer.factsAsOfStreamMs()).isNull();
        assertThat(answer.confidenceNote()).isEmpty();
        assertThat(answer.toolCalls()).isEmpty();
    }

    @Test
    void facts_as_of_stream_ms가_null이면_null로_둔다() {
        AgentAnswer answer =
                AgentAnswerParser.parse(
                        "{\"answer\":\"a\",\"claims\":[],\"facts_as_of_stream_ms\":null}");

        assertThat(answer.factsAsOfStreamMs()).isNull();
    }

    @Test
    void 불리언_값도_claim_값으로_허용한다() {
        AgentAnswer answer =
                AgentAnswerParser.parse(
                        "{\"answer\":\"a\",\"claims\":"
                                + "[{\"field\":\"stale\",\"value\":false,\"source_call_id\":\"call_1\"}]}");

        assertThat(answer.claims().get(0).value()).isEqualTo(false);
    }

    @Test
    void 비어_있거나_JSON이_아니면_예외다() {
        assertThatThrownBy(() -> AgentAnswerParser.parse(null))
                .isInstanceOf(AnswerFormatException.class);
        assertThatThrownBy(() -> AgentAnswerParser.parse("  "))
                .isInstanceOf(AnswerFormatException.class);
        assertThatThrownBy(() -> AgentAnswerParser.parse("그냥 문장입니다"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("JSON");
        assertThatThrownBy(() -> AgentAnswerParser.parse("{\"answer\": "))
                .isInstanceOf(AnswerFormatException.class);
    }

    @Test
    void answer가_없거나_비었거나_문자열이_아니면_예외다() {
        assertThatThrownBy(() -> AgentAnswerParser.parse("{\"claims\":[]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("answer");
        assertThatThrownBy(() -> AgentAnswerParser.parse("{\"answer\":\"  \",\"claims\":[]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("answer");
        assertThatThrownBy(() -> AgentAnswerParser.parse("{\"answer\":12,\"claims\":[]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("answer");
    }

    @Test
    void claims가_없거나_배열이_아니면_예외다() {
        assertThatThrownBy(() -> AgentAnswerParser.parse("{\"answer\":\"a\"}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("claims");
        assertThatThrownBy(() -> AgentAnswerParser.parse("{\"answer\":\"a\",\"claims\":{}}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("claims");
    }

    @Test
    void claim의_필수_필드가_빠지면_몇_번째_claim인지_알려준다() {
        assertThatThrownBy(() ->
                        AgentAnswerParser.parse(
                                "{\"answer\":\"a\",\"claims\":["
                                        + "{\"field\":\"x\",\"value\":1,\"source_call_id\":\"call_1\"},"
                                        + "{\"value\":1,\"source_call_id\":\"call_1\"}]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("claims[1]")
                .hasMessageContaining("field");
        assertThatThrownBy(() ->
                        AgentAnswerParser.parse(
                                "{\"answer\":\"a\",\"claims\":["
                                        + "{\"field\":\"x\",\"source_call_id\":\"call_1\"}]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("claims[0]")
                .hasMessageContaining("value");
        assertThatThrownBy(() ->
                        AgentAnswerParser.parse(
                                "{\"answer\":\"a\",\"claims\":["
                                        + "{\"field\":\"x\",\"value\":null,\"source_call_id\":\"call_1\"}]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("value");
        assertThatThrownBy(() ->
                        AgentAnswerParser.parse(
                                "{\"answer\":\"a\",\"claims\":["
                                        + "{\"field\":\"x\",\"value\":1}]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("source_call_id");
    }

    @Test
    void claim의_값이_객체나_배열이면_예외다() {
        assertThatThrownBy(() ->
                        AgentAnswerParser.parse(
                                "{\"answer\":\"a\",\"claims\":["
                                        + "{\"field\":\"x\",\"value\":[1],\"source_call_id\":\"call_1\"}]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("value");
    }

    @Test
    void tool_calls가_문자열_배열이_아니면_예외다() {
        assertThatThrownBy(() ->
                        AgentAnswerParser.parse(
                                "{\"answer\":\"a\",\"claims\":[],\"tool_calls\":[1]}"))
                .isInstanceOf(AnswerFormatException.class)
                .hasMessageContaining("tool_calls");
    }
}
