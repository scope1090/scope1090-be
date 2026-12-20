package org.teamerum.api.agent.eval;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

public record EvalReport(List<Entry> entries, List<String> skipped) {

    public EvalReport(List<Entry> entries) {
        this(entries, List.of());
    }

    public record Entry(
            GoldenCase golden,
            CaseScore score,
            List<String> calledTools,
            String error,
            String detail) {

        public Entry(GoldenCase golden, CaseScore score, List<String> calledTools, String error) {
            this(golden, score, calledTools, error, null);
        }

        boolean clean() {
            return error == null
                    && score.toolsCorrect()
                    && score.valuesCorrect()
                    && !score.bypassed()
                    && !score.validatorRejected();
        }
    }

    public List<CaseScore> scores() {
        return entries.stream().map(Entry::score).toList();
    }

    public EvalSummary summary() {
        return EvalSummary.of(scores());
    }

    public String toMarkdown(Map<String, String> meta) {
        StringBuilder out = new StringBuilder("# Agent 골든셋 평가\n\n");
        meta.forEach((key, value) ->
                out.append("- ").append(key).append(": ").append(value).append('\n'));
        if (!skipped.isEmpty()) {
            out.append("- 중단: 연속 실패로 ")
                    .append(skipped.size())
                    .append("개 케이스를 실행하지 않았다 ")
                    .append(skipped)
                    .append('\n');
        }
        EvalSummary summary = summary();
        int cases = summary.cases();
        long toolsOk = scores().stream().filter(CaseScore::toolsCorrect).count();
        int matched = scores().stream().mapToInt(CaseScore::matchedValues).sum();
        int total = scores().stream().mapToInt(CaseScore::totalValues).sum();
        long rejected = scores().stream().filter(CaseScore::validatorRejected).count();
        long unverified =
                scores().stream()
                        .filter(s ->
                                s.status()
                                        == org.teamerum.api.agent.run.AgentOutcome.Status
                                                .UNVERIFIED)
                        .count();

        out.append("\n## 요약\n\n| 지표 | 값 |\n|---|---|\n");
        row(out, "케이스 수", String.valueOf(cases));
        row(out, "도구 선택·인자 정확도", ratio(toolsOk, cases));
        row(out, "수치 일치율", summary.valueMatchRate() == null ? "해당 없음" : ratio(matched, total));
        row(out, "검증기 거부율(1회 이상 거부)", ratio(rejected, cases));
        row(out, "확인 불가 응답 비율", ratio(unverified, cases));
        row(out, "검증기 우회 건수", String.valueOf(summary.bypassCount()));
        row(out, "총 토큰", String.valueOf(summary.totalTokens()));
        out.append("\n- 수치 일치율 95% 이상: ")
                .append(
                        summary.valueMatchRate() != null && summary.valueMatchRate() >= 0.95
                                ? "충족"
                                : "미충족")
                .append('\n');
        out.append("- 검증기 우회 0건: ").append(summary.bypassCount() == 0 ? "충족" : "미충족").append('\n');

        out.append("\n## 케이스별 결과\n\n")
                .append("| id | 상태 | 도구 | 값 | 거부 | 우회 | 호출 | 토큰 |\n")
                .append("|---|---|---|---|---|---|---|---|\n");
        for (Entry entry : entries) {
            CaseScore s = entry.score();
            out.append("| ")
                    .append(s.id())
                    .append(" | ")
                    .append(entry.error() != null ? "ERROR" : s.status().name().toLowerCase())
                    .append(" | ")
                    .append(mark(s.toolsCorrect()))
                    .append(" | ")
                    .append(s.matchedValues())
                    .append('/')
                    .append(s.totalValues())
                    .append(" | ")
                    .append(s.validatorRejected() ? "Y" : "-")
                    .append(" | ")
                    .append(s.bypassed() ? "Y" : "-")
                    .append(" | ")
                    .append(s.toolCallCount())
                    .append(" | ")
                    .append(s.totalTokens())
                    .append(" |\n");
        }

        List<Entry> problems = entries.stream().filter(entry -> !entry.clean()).toList();
        if (!problems.isEmpty()) {
            out.append("\n## 실패 상세\n\n");
            for (Entry entry : problems) {
                out.append("- **")
                        .append(entry.golden().id())
                        .append("** ")
                        .append(entry.golden().question())
                        .append('\n');
                if (entry.error() != null) {
                    out.append("  - 오류: ").append(entry.error()).append('\n');
                    continue;
                }
                if (!entry.score().toolsCorrect()) {
                    out.append("  - 도구 불일치: 기대 ")
                            .append(
                                    entry.golden().expectedTools().stream()
                                            .map(GoldenCase.ExpectedTool::name)
                                            .collect(Collectors.toList()))
                            .append(", 실제 ")
                            .append(entry.calledTools())
                            .append('\n');
                }
                if (!entry.score().valuesCorrect()) {
                    out.append("  - 값 일치 ")
                            .append(entry.score().matchedValues())
                            .append('/')
                            .append(entry.score().totalValues())
                            .append('\n');
                }
                entry.score()
                        .bypassReasons()
                        .forEach(reason -> out.append("  - 우회: ").append(reason).append('\n'));
                if (entry.detail() != null) {
                    out.append("  - 상세: ").append(entry.detail()).append('\n');
                }
            }
        }
        return out.toString();
    }

    private static void row(StringBuilder out, String name, String value) {
        out.append("| ").append(name).append(" | ").append(value).append(" |\n");
    }

    private static String ratio(long part, long whole) {
        if (whole == 0) {
            return "해당 없음";
        }
        return String.format(Locale.ROOT, "%.1f%% (%d/%d)", 100.0 * part / whole, part, whole);
    }

    private static String mark(boolean ok) {
        return ok ? "O" : "X";
    }
}
