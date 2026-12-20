package org.teamerum.api.agent.validate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolStatus;

public final class AnswerTextValidator {

    private static final Pattern NUMBER =
            Pattern.compile("(?<![A-Za-z0-9_.])-?\\d+(?:,\\d{3})*(?:\\.\\d+)?");
    private static final List<String> NOW_WORDS = List.of("현재", "지금");
    private static final long FRESH_AGE_SEC = 60;

    private AnswerTextValidator() {}

    public static List<Violation> validate(AgentAnswer answer, List<ToolCallRecord> calls) {
        List<ToolCallRecord> okCalls =
                calls.stream().filter(call -> call.result().status() == ToolStatus.OK).toList();
        List<Violation> violations = new ArrayList<>();
        violations.addAll(numbers(answer, okCalls, calls));
        violations.addAll(freshness(answer, okCalls));
        return List.copyOf(violations);
    }

    private static List<Violation> numbers(
            AgentAnswer answer, List<ToolCallRecord> okCalls, List<ToolCallRecord> allCalls) {
        Set<String> allowed = new HashSet<>();
        for (ToolCallRecord call : okCalls) {
            addTree(allowed, ResultData.of(call), null);
        }
        for (ToolCallRecord call : allCalls) {
            addTree(allowed, call.input(), null);
            addWindowUnits(allowed, call.input());
        }
        Map<String, String> unknown = new LinkedHashMap<>();
        Matcher matcher = NUMBER.matcher(answer.answer());
        while (matcher.find()) {
            String token = matcher.group();
            String normalized = normalize(token);
            if (!allowed.contains(normalized)) {
                unknown.putIfAbsent(normalized, token);
            }
        }
        String advice =
                okCalls.isEmpty()
                        ? "성공한 도구 결과가 없으므로 숫자를 쓰지 말고, '입력이 올바르지 않아 조회하지 못했습니다'처럼 숫자 없이 답하세요"
                        : "결과에 있는 값을 그대로 인용하세요";
        return unknown.values().stream()
                .map(token ->
                        new Violation(
                                Violation.Code.NUMBER_NOT_IN_RESULT,
                                "answer의 숫자 " + token + "이(가) claims나 도구 결과에 없습니다. " + advice))
                .toList();
    }

    private static List<Violation> freshness(AgentAnswer answer, List<ToolCallRecord> okCalls) {
        if (okCalls.isEmpty() || NOW_WORDS.stream().noneMatch(answer.answer()::contains)) {
            return List.of();
        }
        Set<String> cited = new HashSet<>();
        answer.claims().forEach(claim -> cited.add(claim.sourceCallId()));
        List<ToolCallRecord> relevant =
                okCalls.stream().filter(call -> cited.contains(call.callId())).toList();
        if (relevant.isEmpty()) {
            relevant = okCalls;
        }
        List<BigDecimal> ages = new ArrayList<>();
        for (ToolCallRecord call : relevant) {
            collectAges(ResultData.of(call), ages);
        }
        if (ages.isEmpty()) {
            return List.of(
                    new Violation(
                            Violation.Code.STALE_CURRENT,
                            "근거 데이터에 age_sec이 없어서 '현재'라고 표현할 수 없습니다. " + "'N초/분 전 기준'으로 표기하세요"));
        }
        BigDecimal oldest = ages.stream().max(BigDecimal::compareTo).orElseThrow();
        if (oldest.compareTo(BigDecimal.valueOf(FRESH_AGE_SEC)) > 0) {
            return List.of(
                    new Violation(
                            Violation.Code.STALE_CURRENT,
                            "근거 데이터의 age_sec이 "
                                    + oldest.toPlainString()
                                    + "초라서 '현재'라고 표현할 수 없습니다. "
                                    + "'N초/분 전 기준'으로 표기하세요"));
        }
        return List.of();
    }

    private static void collectAges(Object node, List<BigDecimal> ages) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if ("age_sec".equals(entry.getKey()) && entry.getValue() instanceof Number n) {
                    ages.add(new BigDecimal(n.toString()));
                } else {
                    collectAges(entry.getValue(), ages);
                }
            }
        } else if (node instanceof List<?> list) {
            list.forEach(item -> collectAges(item, ages));
        }
    }

    private static void addTree(Set<String> allowed, Object node, String key) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                addTree(allowed, entry.getValue(), String.valueOf(entry.getKey()));
            }
        } else if (node instanceof List<?> list) {
            list.forEach(item -> addTree(allowed, item, key));
        } else {
            addValue(allowed, node);
            if ("age_sec".equals(key) && node instanceof Number n) {
                addAgeUnits(allowed, new BigDecimal(n.toString()));
            }
        }
    }

    private static void addWindowUnits(Set<String> allowed, Map<String, Object> input) {
        if (input.get("from_ms") instanceof Number from
                && input.get("to_ms") instanceof Number to) {
            BigDecimal span =
                    new BigDecimal(to.toString()).subtract(new BigDecimal(from.toString()));
            addRatios(allowed, span, 60_000, 3_600_000, 86_400_000);
        }
        if (input.get("window_min") instanceof Number minutes) {
            addRatios(allowed, new BigDecimal(minutes.toString()), 60, 1_440);
        }
    }

    private static void addRatios(Set<String> allowed, BigDecimal value, int... divisors) {
        for (int divisor : divisors) {
            BigDecimal ratio = value.divide(BigDecimal.valueOf(divisor), 6, RoundingMode.HALF_UP);
            allowed.add(normalize(ratio.setScale(0, RoundingMode.DOWN).toPlainString()));
            allowed.add(normalize(ratio.setScale(0, RoundingMode.HALF_UP).toPlainString()));
        }
    }

    private static void addAgeUnits(Set<String> allowed, BigDecimal seconds) {
        for (int unit : new int[] {60, 3600}) {
            BigDecimal ratio = seconds.divide(BigDecimal.valueOf(unit), 6, RoundingMode.HALF_UP);
            allowed.add(normalize(ratio.setScale(0, RoundingMode.DOWN).toPlainString()));
            allowed.add(normalize(ratio.setScale(0, RoundingMode.HALF_UP).toPlainString()));
        }
    }

    private static void addValue(Set<String> allowed, Object value) {
        if (value instanceof Number number) {
            allowed.add(normalize(number.toString()));
        } else if (value instanceof String text) {
            Matcher matcher = NUMBER.matcher(text);
            while (matcher.find()) {
                allowed.add(normalize(matcher.group()));
            }
        }
    }

    private static String normalize(String number) {
        return new BigDecimal(number.replace(",", "")).stripTrailingZeros().toPlainString();
    }
}
