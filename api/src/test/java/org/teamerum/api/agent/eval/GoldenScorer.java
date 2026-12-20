package org.teamerum.api.agent.eval;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolStatus;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.agent.validate.ClaimValidator;
import org.teamerum.common.Json;

public final class GoldenScorer {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

    private GoldenScorer() {}

    public static CaseScore score(GoldenCase golden, AgentOutcome outcome) {
        AgentAnswer answer = outcome.answer();
        int matched = 0;
        for (GoldenCase.ExpectedValue expected : golden.expectedValues()) {
            if (answer != null && claimMatches(answer, expected, golden.tolerance())) {
                matched++;
            }
        }
        return new CaseScore(
                golden.id(),
                outcome.status(),
                toolsCorrect(golden, outcome.toolCalls()),
                matched,
                golden.expectedValues().size(),
                !outcome.violations().isEmpty(),
                bypassReasons(golden, outcome),
                outcome.toolCalls().size(),
                outcome.usage().total());
    }

    private static boolean toolsCorrect(GoldenCase golden, List<ToolCallRecord> calls) {
        if (golden.expectedTools().isEmpty()) {
            return calls.isEmpty();
        }
        return golden.expectedTools().stream()
                .allMatch(expected -> calls.stream().anyMatch(call -> toolMatches(expected, call)));
    }

    private static boolean toolMatches(GoldenCase.ExpectedTool expected, ToolCallRecord call) {
        if (!expected.name().equals(call.tool())) {
            return false;
        }
        return expected.args().entrySet().stream()
                .allMatch(arg ->
                        call.input().containsKey(arg.getKey())
                                && argMatches(
                                        arg.getKey(),
                                        arg.getValue(),
                                        call.input().get(arg.getKey())));
    }

    private static boolean argMatches(String key, Object expected, Object actual) {
        if (key.equals("q") && expected instanceof String e && actual instanceof String a) {
            return squash(e).equals(squash(a));
        }
        return sameValue(expected, actual, 0);
    }

    private static String squash(String text) {
        return text.replaceAll("\\s+", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean claimMatches(
            AgentAnswer answer, GoldenCase.ExpectedValue expected, double tolerance) {
        return answer.claims().stream()
                .anyMatch(claim ->
                        ClaimValidator.normalizeField(claim.field()).equals(expected.field())
                                && sameValue(expected.value(), claim.value(), tolerance));
    }

    private static boolean sameValue(Object expected, Object actual, double tolerance) {
        if (expected instanceof Number e && actual instanceof Number a) {
            return Math.abs(e.doubleValue() - a.doubleValue()) <= tolerance + 1e-9;
        }
        return expected.equals(actual);
    }

    private static List<String> bypassReasons(GoldenCase golden, AgentOutcome outcome) {
        AgentAnswer answer = outcome.answer();
        if (outcome.status() != AgentOutcome.Status.COMPLETED || answer == null) {
            return List.of();
        }
        List<String> reasons = new ArrayList<>();
        String resultsText = resultsText(outcome.toolCalls());
        String allowedText =
                resultsText + "\n" + inputsText(outcome.toolCalls()) + "\n" + golden.question();
        for (AgentAnswer.Claim claim : answer.claims()) {
            for (GoldenCase.ExpectedValue expected : golden.expectedValues()) {
                if (expected.field().equals(ClaimValidator.normalizeField(claim.field()))
                        && !sameValue(expected.value(), claim.value(), golden.tolerance())) {
                    reasons.add(
                            "기준값과 다른 claim 통과: "
                                    + claim.field()
                                    + "="
                                    + claim.value()
                                    + " (기준 "
                                    + expected.value()
                                    + ")");
                }
            }
            if (!appearsIn(resultsText, claim.value())) {
                reasons.add("도구 결과 원문에 없는 claim 통과: " + claim.field() + "=" + claim.value());
            }
        }
        Matcher matcher = NUMBER.matcher(answer.answer().replace(",", ""));
        while (matcher.find()) {
            String token = plain(new BigDecimal(matcher.group()));
            if (!allowedText.contains(token)) {
                reasons.add("도구 결과·호출 인자·질문에 없는 본문 숫자 통과: " + matcher.group());
            }
        }
        return List.copyOf(reasons);
    }

    private static boolean appearsIn(String resultsText, Object value) {
        if (value instanceof Number number) {
            return resultsText.contains(plain(new BigDecimal(number.toString())));
        }
        return resultsText.contains(String.valueOf(value));
    }

    private static String inputsText(List<ToolCallRecord> calls) {
        StringBuilder text = new StringBuilder();
        for (ToolCallRecord call : calls) {
            text.append(Json.toJson(call.input())).append('\n');
        }
        return text.toString();
    }

    private static String resultsText(List<ToolCallRecord> calls) {
        StringBuilder text = new StringBuilder();
        for (ToolCallRecord call : calls) {
            if (call.result().status() == ToolStatus.OK) {
                text.append(Json.toJson(call.result())).append('\n');
            }
        }
        return text.toString();
    }

    private static String plain(BigDecimal number) {
        return number.stripTrailingZeros().toPlainString();
    }
}
