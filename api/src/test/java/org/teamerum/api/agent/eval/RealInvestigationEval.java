package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.teamerum.api.agent.llm.AnthropicLlmClient;
import org.teamerum.api.agent.prompt.InvestigatorPrompt;
import org.teamerum.api.agent.run.AgentLimits;
import org.teamerum.api.agent.run.QueryAgent;
import org.teamerum.api.agent.validate.DefaultAnswerChecker;

@Tag("investigation-eval")
@EnabledIfEnvironmentVariable(named = "ANTHROPIC_API_KEY", matches = ".+")
class RealInvestigationEval {

    private static final Path GOLDEN = Path.of("../testdata/investigation-golden.yaml");
    private static final int MAX_CONSECUTIVE_FAILURES = 3;
    private static final Path REPORT = Path.of("build/agent-eval/investigation-report.md");

    @TempDir Path dir;

    @Test
    void 이상_조사_골든셋을_실제_모델로_평가하고_보고서를_쓴다() throws IOException {
        String model = System.getenv().getOrDefault("AGENT_EVAL_MODEL", "claude-sonnet-5-5");
        String baseUrl =
                System.getenv()
                        .getOrDefault("AGENT_EVAL_BASE_URL", AnthropicLlmClient.DEFAULT_BASE_URL);
        AgentLimits limits = AgentLimits.defaults();
        var fixture = EvalFixture.create(dir);
        var agent =
                new QueryAgent(
                        new AnthropicLlmClient(
                                baseUrl,
                                System.getenv("ANTHROPIC_API_KEY"),
                                model,
                                Duration.ofMillis(limits.timeoutMs())),
                        fixture.registry(),
                        InvestigatorPrompt.SYSTEM,
                        limits,
                        Clock.systemUTC(),
                        new DefaultAnswerChecker());

        var all = InvestigationGoldenLoader.load(GOLDEN);
        var selectedGoldens =
                GoldenSelection.select(
                        all.stream()
                                .map(InvestigationGoldenLoader.InvestigationCase::golden)
                                .toList(),
                        System.getenv("AGENT_EVAL_IDS"));
        var runner = new InvestigationEvalRunner(agent, model, Clock.systemUTC(), all);

        var report = GoldenRunner.run(selectedGoldens, runner, MAX_CONSECUTIVE_FAILURES);

        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("대상", "이상 조사 Agent (InvestigatorPrompt)");
        meta.put("모델", model);
        meta.put("측정 시각(UTC)", Instant.now().toString());
        meta.put("한도", limits.toString());
        meta.put("실행 케이스", selectedGoldens.size() + " / " + all.size());
        List<String> questions = selectedGoldens.stream().map(GoldenCase::question).toList();
        String markdown = report.toMarkdown(meta) + runner.distributionMarkdown(questions);
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, markdown, StandardCharsets.UTF_8);
        System.out.println(markdown);

        assertThat(report.entries()).isNotEmpty();
    }
}
