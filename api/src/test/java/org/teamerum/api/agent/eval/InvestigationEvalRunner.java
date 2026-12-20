package org.teamerum.api.agent.eval;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.teamerum.api.agent.investigate.EventInvestigator;
import org.teamerum.api.agent.investigate.InvestigationResult;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.event.EventView;

final class InvestigationEvalRunner implements AgentRunner {

    static final String NOT_STORED = "NOT_STORED";
    static final String FAILED = "FAILED";

    private final EventInvestigator investigator;
    private final Map<String, EventView> eventsByQuestion = new LinkedHashMap<>();
    private final Map<String, String> storedStatus = new LinkedHashMap<>();
    private RuntimeException lastFailure;

    InvestigationEvalRunner(
            AgentRunner agent,
            String model,
            Clock clock,
            List<InvestigationGoldenLoader.InvestigationCase> cases) {
        AgentRunner recording =
                question -> {
                    try {
                        return agent.run(question);
                    } catch (RuntimeException e) {
                        lastFailure = e;
                        throw e;
                    }
                };
        this.investigator = new EventInvestigator(recording, model, clock);
        cases.forEach(item -> eventsByQuestion.put(item.golden().question(), item.event()));
    }

    @Override
    public AgentOutcome run(String question) {
        EventView event = eventsByQuestion.get(question);
        if (event == null) {
            throw new IllegalArgumentException("골든셋에 없는 질문입니다");
        }
        lastFailure = null;
        InvestigationResult result = investigator.run(event);
        storedStatus.put(
                question, result.storable() ? result.analysis().status().name() : NOT_STORED);
        if (result.outcome() == null) {
            throw lastFailure != null
                    ? lastFailure
                    : new IllegalStateException("조사 결과에 실행 결과가 없습니다");
        }
        return result.outcome();
    }

    String storedStatus(String question) {
        return storedStatus.getOrDefault(question, FAILED);
    }

    String distributionMarkdown(List<String> questions) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String name : List.of("OK", "REJECTED", "ERROR", NOT_STORED, FAILED)) {
            counts.put(name, 0);
        }
        questions.forEach(question -> counts.merge(storedStatus(question), 1, Integer::sum));
        StringBuilder out = new StringBuilder("\n## 저장 상태 분포\n\n| 상태 | 건수 |\n|---|---|\n");
        counts.forEach((name, count) ->
                out.append("| ").append(label(name)).append(" | ").append(count).append(" |\n"));
        return out.toString();
    }

    private static String label(String name) {
        return switch (name) {
            case NOT_STORED -> "NOT_STORED (모델 호출 실패, 저장하지 않음)";
            case FAILED -> "FAILED (그 밖의 실행 오류)";
            default -> name;
        };
    }
}
