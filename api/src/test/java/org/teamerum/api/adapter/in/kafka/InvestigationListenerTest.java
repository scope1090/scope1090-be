package org.teamerum.api.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import org.teamerum.api.agent.investigate.EventInvestigator;
import org.teamerum.api.agent.investigate.InvestigationCooldown;
import org.teamerum.api.agent.investigate.InvestigationGate;
import org.teamerum.api.agent.llm.LlmClientException;
import org.teamerum.api.agent.llm.Usage;
import org.teamerum.api.agent.run.AgentMetrics;
import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.agent.run.AgentOutcome.Status;
import org.teamerum.api.agent.run.AgentRunner;
import org.teamerum.api.agent.run.SlidingWindowLimiter;
import org.teamerum.api.agent.tool.ToolCallRecord;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.validate.AgentAnswer;
import org.teamerum.api.event.AnalysisStatus;
import org.teamerum.api.event.EventAnalysis;
import org.teamerum.api.port.AnalysisSaveResult;
import org.teamerum.api.port.AnalysisStoreUnavailableException;
import org.teamerum.api.port.EventAnalysisWriter;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.EventType;
import org.teamerum.common.model.Topics;

class InvestigationListenerTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long TEN_MIN = 600_000L;
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC);
    private static final List<ToolCallRecord> CALLS =
            List.of(
                    new ToolCallRecord(
                            "call_1",
                            "get_aircraft_detail",
                            Map.of(),
                            ToolResult.noData("call_1", "x")));

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final List<String> questions = new ArrayList<>();
    private final List<EventAnalysis> saved = new ArrayList<>();
    private final Deque<Object> saveResults = new ArrayDeque<>();
    private AgentRunner runner = question -> completed();
    private int hourlyCap = 1_000;

    private InvestigationListener listener() {
        EventInvestigator investigator =
                new EventInvestigator(
                        question -> {
                            questions.add(question);
                            return runner.run(question);
                        },
                        "claude-haiku-5-5",
                        CLOCK);
        EventAnalysisWriter writer =
                analysis -> {
                    saved.add(analysis);
                    Object next =
                            saveResults.isEmpty() ? AnalysisSaveResult.SAVED : saveResults.poll();
                    if (next instanceof RuntimeException e) {
                        throw e;
                    }
                    return (AnalysisSaveResult) next;
                };
        InvestigationGate gate =
                new InvestigationGate(
                        CLOCK,
                        TEN_MIN,
                        new InvestigationCooldown(CLOCK, TEN_MIN, 100),
                        new SlidingWindowLimiter(CLOCK, hourlyCap, 3_600_000L));
        return new InvestigationListener(
                investigator, writer, gate, new AgentMetrics(meters), 3, 0);
    }

    private static AgentOutcome completed() {
        AgentAnswer answer = new AgentAnswer("고도가 낮아졌습니다.", List.of(), null, null, List.of());
        return new AgentOutcome(
                Status.COMPLETED, answer.answer(), CALLS, new Usage(900, 120), List.of(), answer);
    }

    private double count(String name, String tag, String value) {
        var search = meters.find(name).tag(tag, value).counter();
        return search == null ? 0.0 : search.count();
    }

    private static ConsumerRecord<String, String> record(EventType type, String icao24, long emit) {
        AircraftEvent event =
                AircraftEvent.of(type, icao24, "KAL123", NOW - 5_000, 37.5, 126.5, null, null);
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>(Topics.EVENTS, 0, 0, icao24, Json.toJson(event));
        record.headers().add("emit_wall_ms", Long.toString(emit).getBytes(StandardCharsets.UTF_8));
        return record;
    }

    @SafeVarargs
    private void receiveAll(ConsumerRecord<String, String>... records) {
        listener().onMessage(List.of(records), ack);
    }

    @Test
    void 조사_대상_이벤트를_조사해_저장하고_ack한다() {
        receiveAll(record(EventType.RAPID_DESCENT, "71be01", NOW));

        assertThat(questions).hasSize(1);
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().eventId()).isEqualTo("RAPID_DESCENT:71be01:" + (NOW - 5_000));
        assertThat(saved.getFirst().status()).isEqualTo(AnalysisStatus.OK);
        assertThat(count("agent.investigations", "status", "ok")).isEqualTo(1.0);
        assertThat(count("agent.tool.calls", "tool", "get_aircraft_detail")).isEqualTo(1.0);
        assertThat(meters.get("agent.tokens").tag("direction", "input").counter().count())
                .isEqualTo(900.0);
        verify(ack).acknowledge();
    }

    @Test
    void 조사하지_않는_유형은_모델을_부르지_않고_건너뛴다() {
        receiveAll(record(EventType.TAKEOFF, "71be01", NOW));

        assertThat(questions).isEmpty();
        assertThat(saved).isEmpty();
        assertThat(count("agent.investigations.skipped", "reason", "unsupported")).isEqualTo(1.0);
        verify(ack).acknowledge();
    }

    @Test
    void 발행된_지_오래된_이벤트는_건너뛴다() {
        receiveAll(record(EventType.SIGNAL_LOST, "71be01", NOW - TEN_MIN - 1));

        assertThat(questions).isEmpty();
        assertThat(count("agent.investigations.skipped", "reason", "stale")).isEqualTo(1.0);
    }

    @Test
    void 같은_항공기의_두번째_이벤트는_쿨다운으로_건너뛴다() {
        receiveAll(
                record(EventType.RAPID_DESCENT, "71be01", NOW),
                record(EventType.SIGNAL_LOST, "71be01", NOW),
                record(EventType.SIGNAL_LOST, "71be02", NOW));

        assertThat(questions).hasSize(2);
        assertThat(saved).hasSize(2);
        assertThat(count("agent.investigations.skipped", "reason", "cooldown")).isEqualTo(1.0);
    }

    @Test
    void 시간당_상한을_넘은_이벤트는_모델을_부르지_않고_건너뛴다() {
        hourlyCap = 2;

        receiveAll(
                record(EventType.SIGNAL_LOST, "71be01", NOW),
                record(EventType.SIGNAL_LOST, "71be02", NOW),
                record(EventType.SIGNAL_LOST, "71be03", NOW));

        assertThat(questions).hasSize(2);
        assertThat(saved).hasSize(2);
        assertThat(count("agent.investigations.skipped", "reason", "capped")).isEqualTo(1.0);
        verify(ack).acknowledge();
    }

    @Test
    void 상한으로_건너뛴_항공기는_쿨다운으로_세지_않는다() {
        hourlyCap = 1;

        receiveAll(
                record(EventType.SIGNAL_LOST, "71be01", NOW),
                record(EventType.SIGNAL_LOST, "71be02", NOW),
                record(EventType.SIGNAL_LOST, "71be02", NOW));

        assertThat(questions).hasSize(1);
        assertThat(count("agent.investigations.skipped", "reason", "capped")).isEqualTo(2.0);
        assertThat(meters.find("agent.investigations.skipped").tag("reason", "cooldown").counter())
                .isNull();
    }

    @Test
    void 읽을_수_없는_record는_건너뛰고_나머지를_처리한다() {
        ConsumerRecord<String, String> broken =
                new ConsumerRecord<>(Topics.EVENTS, 0, 0, "71be01", "{");
        ConsumerRecord<String, String> noKey =
                new ConsumerRecord<>(
                        Topics.EVENTS,
                        0,
                        0,
                        null,
                        record(EventType.SIGNAL_LOST, "71be01", NOW).value());
        ConsumerRecord<String, String> tombstone =
                new ConsumerRecord<>(Topics.EVENTS, 0, 0, "71be01", null);
        ConsumerRecord<String, String> mismatch =
                new ConsumerRecord<>(
                        Topics.EVENTS,
                        0,
                        0,
                        "71be09",
                        record(EventType.SIGNAL_LOST, "71be01", NOW).value());

        receiveAll(
                broken, noKey, tombstone, mismatch, record(EventType.SIGNAL_LOST, "71be02", NOW));

        assertThat(count("agent.investigations.skipped", "reason", "parse")).isEqualTo(4.0);
        assertThat(saved).hasSize(1);
        verify(ack).acknowledge();
    }

    @Test
    void emit_wall_ms_헤더가_없으면_record_시각으로_판정한다() {
        AircraftEvent event =
                AircraftEvent.of(
                        EventType.SIGNAL_LOST, "71be01", null, NOW - 1_000, 1.0, 2.0, null, null);
        ConsumerRecord<String, String> fresh =
                new ConsumerRecord<>(
                        Topics.EVENTS,
                        0,
                        0,
                        NOW - 1_000,
                        TimestampType.CREATE_TIME,
                        0,
                        0,
                        "71be01",
                        Json.toJson(event),
                        new RecordHeaders(),
                        Optional.empty());
        ConsumerRecord<String, String> unknownTime =
                new ConsumerRecord<>(
                        Topics.EVENTS,
                        0,
                        0,
                        "71be02",
                        Json.toJson(
                                AircraftEvent.of(
                                        EventType.SIGNAL_LOST,
                                        "71be02",
                                        null,
                                        NOW,
                                        1.0,
                                        2.0,
                                        null,
                                        null)));

        receiveAll(fresh, unknownTime);

        assertThat(saved).hasSize(1);
        assertThat(count("agent.investigations.skipped", "reason", "stale")).isEqualTo(1.0);
    }

    @Test
    void 모델_호출이_실패하면_저장하지_않고_다음_이벤트를_계속_처리한다() {
        runner =
                question -> {
                    throw new LlmClientException("unauthorized", 401);
                };

        receiveAll(record(EventType.SIGNAL_LOST, "71be01", NOW));

        assertThat(saved).isEmpty();
        assertThat(count("agent.investigations", "status", "llm_error")).isEqualTo(1.0);
        verify(ack).acknowledge();
    }

    @Test
    void 예상하지_못한_오류도_컨슈머를_멈추지_않고_ack한다() {
        runner =
                question -> {
                    throw new IllegalStateException("boom");
                };

        receiveAll(
                record(EventType.SIGNAL_LOST, "71be01", NOW),
                record(EventType.SIGNAL_LOST, "71be02", NOW));

        assertThat(count("agent.investigations.skipped", "reason", "failed")).isEqualTo(2.0);
        verify(ack).acknowledge();
    }

    @Test
    void 이벤트가_아직_저장되지_않았으면_다시_시도해_저장한다() {
        saveResults.add(AnalysisSaveResult.EVENT_NOT_FOUND);
        saveResults.add(AnalysisSaveResult.EVENT_NOT_FOUND);
        saveResults.add(AnalysisSaveResult.SAVED);

        receiveAll(record(EventType.RAPID_DESCENT, "71be01", NOW));

        assertThat(saved).hasSize(3);
        assertThat(meters.find("agent.investigations.skipped").counters()).isEmpty();
    }

    @Test
    void 끝까지_이벤트가_없으면_세번_시도하고_포기한다() {
        saveResults.add(AnalysisSaveResult.EVENT_NOT_FOUND);
        saveResults.add(AnalysisSaveResult.EVENT_NOT_FOUND);
        saveResults.add(AnalysisSaveResult.EVENT_NOT_FOUND);

        receiveAll(record(EventType.RAPID_DESCENT, "71be01", NOW));

        assertThat(saved).hasSize(3);
        assertThat(count("agent.investigations.skipped", "reason", "event_not_found"))
                .isEqualTo(1.0);
        verify(ack).acknowledge();
    }

    @Test
    void 이미_저장된_이벤트는_다시_저장하지_않는다() {
        saveResults.add(AnalysisSaveResult.ALREADY_EXISTS);

        receiveAll(record(EventType.RAPID_DESCENT, "71be01", NOW));

        assertThat(saved).hasSize(1);
        assertThat(count("agent.investigations.skipped", "reason", "already_exists"))
                .isEqualTo(1.0);
    }

    @Test
    void 저장소_장애는_건너뛰고_컨슈머는_계속_돈다() {
        saveResults.add(new AnalysisStoreUnavailableException(new RuntimeException("db down")));

        receiveAll(
                record(EventType.RAPID_DESCENT, "71be01", NOW),
                record(EventType.SIGNAL_LOST, "71be02", NOW));

        assertThat(saved).hasSize(2);
        assertThat(count("agent.investigations.skipped", "reason", "store_unavailable"))
                .isEqualTo(1.0);
        verify(ack).acknowledge();
    }
}
