package org.teamerum.api.agent;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.teamerum.api.agent.investigate.EventInvestigator;
import org.teamerum.api.agent.investigate.InvestigationCooldown;
import org.teamerum.api.agent.investigate.InvestigationGate;
import org.teamerum.api.agent.llm.AnthropicLlmClient;
import org.teamerum.api.agent.llm.LlmClient;
import org.teamerum.api.agent.prompt.AgentPrompt;
import org.teamerum.api.agent.prompt.InvestigatorPrompt;
import org.teamerum.api.agent.run.AgentLimits;
import org.teamerum.api.agent.run.AgentMetrics;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.run.AgentService;
import org.teamerum.api.agent.run.QueryAgent;
import org.teamerum.api.agent.run.QuestionCache;
import org.teamerum.api.agent.run.SlidingWindowLimiter;
import org.teamerum.api.agent.tool.AircraftTools;
import org.teamerum.api.agent.tool.AirportTools;
import org.teamerum.api.agent.tool.EventTools;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.agent.tool.TrackTools;
import org.teamerum.api.agent.validate.DefaultAnswerChecker;
import org.teamerum.api.airport.AirportDirectory;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.AgentQuota;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.TrackReader;

@Configuration
@ConditionalOnProperty(name = "agent.enabled", havingValue = "true")
public class AgentConfig {

    @Bean
    AircraftTools aircraftTools(LiveIndex index, AircraftReader reader) {
        return new AircraftTools(index, reader);
    }

    @Bean
    EventTools eventTools(LiveIndex index, EventReader reader) {
        return new EventTools(index, reader);
    }

    @Bean
    AirportTools airportTools(
            LiveIndex index,
            EventReader events,
            AirportDirectory airports,
            @Value("${api.geofence.enter-km}") double radiusKm) {
        return new AirportTools(index, events, airports, radiusKm);
    }

    @Bean
    TrackTools trackTools(TrackReader reader) {
        return new TrackTools(reader);
    }

    @Bean
    ToolRegistry toolRegistry(
            AircraftTools aircraft, EventTools events, AirportTools airports, TrackTools tracks) {
        return new ToolRegistry(aircraft, events, airports, tracks);
    }

    @Bean
    AgentLimits agentLimits() {
        return AgentLimits.defaults();
    }

    @Bean
    LlmClient llmClient(
            @Value("${agent.base-url:" + AnthropicLlmClient.DEFAULT_BASE_URL + "}") String baseUrl,
            @Value("${agent.api-key:}") String apiKey,
            @Value("${agent.model}") String model,
            AgentLimits limits) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("agent.enabled=true 에는 환경변수 ANTHROPIC_API_KEY 가 필요합니다");
        }
        return new AnthropicLlmClient(
                baseUrl, apiKey, model, Duration.ofMillis(limits.timeoutMs()));
    }

    @Bean
    AgentRunner agentRunner(LlmClient llm, ToolRegistry tools, AgentLimits limits, Clock clock) {
        return new QueryAgent(
                llm, tools, AgentPrompt.SYSTEM, limits, clock, new DefaultAnswerChecker());
    }

    @Bean
    EventInvestigator eventInvestigator(
            LlmClient llm,
            ToolRegistry tools,
            AgentLimits limits,
            Clock clock,
            @Value("${agent.model}") String model) {
        AgentRunner runner =
                new QueryAgent(
                        llm,
                        tools,
                        InvestigatorPrompt.SYSTEM,
                        limits,
                        clock,
                        new DefaultAnswerChecker());
        return new EventInvestigator(runner, model, clock);
    }

    @Bean
    InvestigationCooldown investigationCooldown(
            Clock clock,
            @Value("${agent.investigator.cooldown-ms:600000}") long cooldownMs,
            @Value("${agent.investigator.cooldown-max-entries:10000}") int maxEntries) {
        return new InvestigationCooldown(clock, cooldownMs, maxEntries);
    }

    @Bean
    InvestigationGate investigationGate(
            Clock clock,
            InvestigationCooldown cooldown,
            @Value("${agent.investigator.max-age-ms:600000}") long maxAgeMs,
            @Value("${agent.investigator.max-per-hour:30}") int maxPerHour) {
        return new InvestigationGate(
                clock, maxAgeMs, cooldown, new SlidingWindowLimiter(clock, maxPerHour, 3_600_000L));
    }

    @Bean
    SlidingWindowLimiter agentLimiter(
            Clock clock, @Value("${agent.rate-limit-per-minute:20}") int limitPerMinute) {
        return new SlidingWindowLimiter(clock, limitPerMinute, 60_000);
    }

    @Bean
    QuestionCache agentQuestionCache(
            Clock clock,
            @Value("${agent.cache-ttl-ms:60000}") long ttlMs,
            @Value("${agent.cache-max-entries:100}") int maxEntries) {
        return new QuestionCache(clock, ttlMs, maxEntries);
    }

    @Bean
    AgentMetrics agentMetrics(MeterRegistry meters) {
        return new AgentMetrics(meters);
    }

    @Bean
    AgentService agentService(
            AgentRunner runner,
            SlidingWindowLimiter limiter,
            QuestionCache cache,
            AgentMetrics metrics,
            AgentQuota quota,
            Clock clock,
            @Value("${agent.daily-limit-per-user:50}") int dailyLimitPerUser) {
        return new AgentService(
                runner, limiter, cache, metrics, quota, clock, dailyLimitPerUser);
    }
}
