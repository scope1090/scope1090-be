package org.teamerum.api.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.teamerum.api.agent.investigate.EventInvestigator;
import org.teamerum.api.agent.investigate.InvestigationCooldown;
import org.teamerum.api.agent.investigate.InvestigationGate;
import org.teamerum.api.agent.llm.AnthropicLlmClient;
import org.teamerum.api.agent.llm.LlmClient;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.run.AgentService;
import org.teamerum.api.agent.run.QueryAgent;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AgentQuota;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.TrackReader;

class AgentConfigTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(AgentConfig.class)
                    .withBean(Clock.class, Clock::systemUTC)
                    .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                    .withBean(LiveIndex.class, () -> mock(LiveIndex.class))
                    .withBean(AircraftReader.class, () -> mock(AircraftReader.class))
                    .withBean(EventReader.class, () -> mock(EventReader.class))
                    .withBean(TrackReader.class, () -> mock(TrackReader.class))
                    .withBean(AgentQuota.class, () -> mock(AgentQuota.class))
                    .withBean(AirportDirectory.class, () -> mock(AirportDirectory.class))
                    .withPropertyValues("api.geofence.enter-km=15");

    @Test
    void 설정이_없으면_Agent_빈을_만들지_않는다() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(AgentService.class);
            assertThat(context).doesNotHaveBean(EventInvestigator.class);
            assertThat(context).doesNotHaveBean(ToolRegistry.class);
            assertThat(context).doesNotHaveBean(LlmClient.class);
        });
    }

    @Test
    void enabled가_false면_Agent_빈을_만들지_않는다() {
        runner.withPropertyValues("agent.enabled=false", "agent.api-key=test-key")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(AgentService.class);
                    assertThat(context).doesNotHaveBean(EventInvestigator.class);
                });
    }

    @Test
    void enabled가_true고_키가_있으면_Agent_빈이_모두_만들어진다() {
        runner.withPropertyValues(
                        "agent.enabled=true", "agent.api-key=test-key", "agent.model=test-model")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AgentService.class);
                    assertThat(context).hasSingleBean(ToolRegistry.class);
                    assertThat(context.getBean(LlmClient.class))
                            .isInstanceOf(AnthropicLlmClient.class);
                    assertThat(context.getBean(AgentRunner.class)).isInstanceOf(QueryAgent.class);
                    assertThat(context).hasSingleBean(EventInvestigator.class);
                    assertThat(context).hasSingleBean(InvestigationCooldown.class);
                    assertThat(context).hasSingleBean(InvestigationGate.class);
                });
    }

    @Test
    void 조사_쿨다운이_0_이하면_기동에_실패한다() {
        runner.withPropertyValues(
                        "agent.enabled=true",
                        "agent.api-key=test-key",
                        "agent.model=test-model",
                        "agent.investigator.cooldown-ms=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void enabled가_true인데_키가_비어_있으면_기동에_실패하고_환경변수_이름을_알려준다() {
        runner.withPropertyValues("agent.enabled=true", "agent.api-key=", "agent.model=test-model")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("ANTHROPIC_API_KEY");
                });
    }
}
