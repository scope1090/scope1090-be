package org.teamerum.api.agent.validate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.teamerum.api.agent.prompt.ToolResultFormatter;
import org.teamerum.api.agent.run.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolStatus;

public final class ClaimValidator {

    private static final int MAX_ACTUAL_VALUES = 3;

    private ClaimValidator() {}

    public record Violation(Code code, String detail) {

        public enum Code {
            UNKNOWN_CALL,
            CALL_WITHOUT_DATA,
            FIELD_NOT_FOUND,
            VALUE_MISMATCH
        }
    }

    public static List<Violation> validate(AgentAnswer answer, List<ToolCallRecord> calls) {
        Map<String, ToolCallRecord> byId = new HashMap<>();
        calls.forEach(call -> byId.put(call.callId(), call));
        List<Violation> violations = new ArrayList<>();
        for (int i = 0; i < answer.claims().size(); i++) {
            check(i, answer.claims().get(i), byId).ifPresent(violations::add);
        }
        return List.copyOf(violations);
    }

    private static Optional<Violation> check(
            int index, AgentAnswer.Claim claim, Map<String, ToolCallRecord> byId) {
        String at = "claims[" + index + "]";
        ToolCallRecord call = byId.get(claim.sourceCallId());
        if (call == null) {
            return violation(
                    Violation.Code.UNKNOWN_CALL,
                    at + ": source_call_id " + claim.sourceCallId() + "에 해당하는 도구 호출이 없습니다");
        }
        if (call.result().status() != ToolStatus.OK) {
            return violation(
                    Violation.Code.CALL_WITHOUT_DATA,
                    at
                            + ": "
                            + claim.sourceCallId()
                            + "는 status "
                            + call.result().status().value()
                            + "라서 근거로 쓸 데이터가 없습니다");
        }
        Set<Object> actual = new LinkedHashSet<>();
        collect(data(call), claim.field(), actual);
        if (actual.isEmpty()) {
            return violation(
                    Violation.Code.FIELD_NOT_FOUND,
                    at + ": " + claim.sourceCallId() + " 결과에 " + claim.field() + " 필드가 없습니다");
        }
        if (actual.stream().noneMatch(value -> same(claim.value(), value))) {
            return violation(
                    Violation.Code.VALUE_MISMATCH,
                    at
                            + ": "
                            + claim.field()
                            + " 값 "
                            + claim.value()
                            + "이(가) "
                            + claim.sourceCallId()
                            + " 결과와 다릅니다. 결과에 있는 값: "
                            + actual.stream().limit(MAX_ACTUAL_VALUES).toList());
        }
        return Optional.empty();
    }

    private static Optional<Violation> violation(Violation.Code code, String detail) {
        return Optional.of(new Violation(code, detail));
    }

    @SuppressWarnings("unchecked")
    private static Object data(ToolCallRecord call) {
        Object tree = ToolResultFormatter.tree(call.result());
        return tree instanceof Map<?, ?> map ? ((Map<String, Object>) map).get("data") : null;
    }

    private static void collect(Object node, String field, Set<Object> out) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object value = entry.getValue();
                if (field.equals(entry.getKey())
                        && (value instanceof Number
                                || value instanceof String
                                || value instanceof Boolean)) {
                    out.add(value);
                } else {
                    collect(value, field, out);
                }
            }
        } else if (node instanceof List<?> list) {
            list.forEach(item -> collect(item, field, out));
        }
    }

    static boolean same(Object claimed, Object actual) {
        if (claimed instanceof Number a && actual instanceof Number b) {
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) == 0;
        }
        return claimed.equals(actual);
    }
}
