package org.teamerum.api.agent.validate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.teamerum.common.Json;

public final class AgentAnswerParser {

    private AgentAnswerParser() {}

    public static AgentAnswer parse(String text) {
        Map<String, Object> root = readObject(text);
        String answer = requiredString(root, "answer", "answer");
        List<AgentAnswer.Claim> claims = claims(root.get("claims"));
        return new AgentAnswer(
                answer,
                claims,
                optionalLong(root.get("facts_as_of_stream_ms")),
                optionalString(root.get("confidence_note")),
                toolCalls(root.get("tool_calls")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readObject(String text) {
        if (text == null || text.isBlank()) {
            throw new AnswerFormatException("응답이 비어 있습니다. JSON 객체 하나로 답해야 합니다");
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end < start) {
            throw new AnswerFormatException("응답에서 JSON 객체를 찾을 수 없습니다");
        }
        try {
            Object parsed = Json.fromJson(text.substring(start, end + 1), Object.class);
            if (parsed instanceof Map<?, ?> map) {
                return (Map<String, Object>) map;
            }
        } catch (RuntimeException e) {
            throw new AnswerFormatException("응답이 올바른 JSON이 아닙니다");
        }
        throw new AnswerFormatException("응답이 JSON 객체가 아닙니다");
    }

    private static List<AgentAnswer.Claim> claims(Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new AnswerFormatException("claims는 배열이어야 합니다");
        }
        List<AgentAnswer.Claim> claims = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            String path = "claims[" + i + "]";
            if (!(list.get(i) instanceof Map<?, ?> item)) {
                throw new AnswerFormatException(path + "는 객체여야 합니다");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> claim = (Map<String, Object>) item;
            String field = requiredString(claim, "field", path + ".field");
            Object value = claim.get("value");
            if (value == null) {
                throw new AnswerFormatException(path + ".value가 필요합니다");
            }
            if (!(value instanceof Number || value instanceof String || value instanceof Boolean)) {
                throw new AnswerFormatException(path + ".value는 숫자, 문자열, 불리언 중 하나여야 합니다");
            }
            String callId = requiredString(claim, "source_call_id", path + ".source_call_id");
            claims.add(new AgentAnswer.Claim(field, value, callId));
        }
        return List.copyOf(claims);
    }

    private static String requiredString(Map<String, Object> map, String key, String path) {
        Object value = map.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new AnswerFormatException(path + "는 비어 있지 않은 문자열이어야 합니다");
        }
        return text;
    }

    private static String optionalString(Object value) {
        return value instanceof String text ? text : "";
    }

    private static Long optionalLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static List<String> toolCalls(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new AnswerFormatException("tool_calls는 문자열 배열이어야 합니다");
        }
        List<String> calls = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text)) {
                throw new AnswerFormatException("tool_calls는 문자열 배열이어야 합니다");
            }
            calls.add(text);
        }
        return List.copyOf(calls);
    }
}
