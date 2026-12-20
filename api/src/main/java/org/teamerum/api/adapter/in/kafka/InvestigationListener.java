package org.teamerum.api.adapter.in.kafka;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.teamerum.api.agent.investigate.EventInvestigator;
import org.teamerum.api.agent.investigate.InvestigationGate;
import org.teamerum.api.agent.investigate.InvestigationGate.Decision;
import org.teamerum.api.agent.investigate.InvestigationResult;
import org.teamerum.api.agent.run.AgentMetrics;
import org.teamerum.api.event.EventAnalysis;
import org.teamerum.api.event.EventView;
import org.teamerum.api.port.AnalysisSaveResult;
import org.teamerum.api.port.AnalysisStoreUnavailableException;
import org.teamerum.api.port.EventAnalysisWriter;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.Topics;
import tools.jackson.databind.JsonNode;

@Component
@ConditionalOnProperty(name = "agent.enabled", havingValue = "true")
public class InvestigationListener {

    private static final String EMIT_WALL_MS_HEADER = "emit_wall_ms";
    private static final Logger log = LoggerFactory.getLogger(InvestigationListener.class);

    private final EventInvestigator investigator;
    private final EventAnalysisWriter writer;
    private final InvestigationGate gate;
    private final AgentMetrics metrics;
    private final int saveAttempts;
    private final long saveRetryDelayMs;

    public InvestigationListener(
            EventInvestigator investigator,
            EventAnalysisWriter writer,
            InvestigationGate gate,
            AgentMetrics metrics,
            @Value("${agent.investigator.save-attempts:3}") int saveAttempts,
            @Value("${agent.investigator.save-retry-delay-ms:2000}") long saveRetryDelayMs) {
        this.investigator = investigator;
        this.writer = writer;
        this.gate = gate;
        this.metrics = metrics;
        this.saveAttempts = saveAttempts;
        this.saveRetryDelayMs = saveRetryDelayMs;
    }

    @KafkaListener(
            topics = Topics.EVENTS,
            groupId = Topics.GROUP_AGENT_INVESTIGATOR,
            concurrency = "1",
            properties = {"max.poll.records=1"})
    public void onMessage(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        for (ConsumerRecord<String, String> record : records) {
            try {
                handle(record);
            } catch (RuntimeException e) {
                metrics.investigationSkipped("failed");
                log.error(
                        "agent_investigate status=failed partition={} offset={}",
                        record.partition(),
                        record.offset(),
                        e);
            }
        }
        ack.acknowledge();
    }

    private void handle(ConsumerRecord<String, String> record) {
        AircraftEvent event = parse(record);
        if (event == null) {
            metrics.investigationSkipped("parse");
            return;
        }
        Decision decision = gate.check(event.type().name(), event.icao24(), emitWallMs(record));
        if (decision != Decision.PROCEED) {
            metrics.investigationSkipped(decision.name().toLowerCase());
            return;
        }
        InvestigationResult result;
        try {
            result = investigator.run(toView(event));
        } catch (IllegalArgumentException e) {
            metrics.investigationSkipped("invalid");
            return;
        }
        recordMetrics(result);
        if (result.storable()) {
            save(result.analysis());
        }
    }

    private static AircraftEvent parse(ConsumerRecord<String, String> record) {
        if (record.key() == null || record.value() == null) {
            return null;
        }
        try {
            AircraftEvent event = Json.fromJson(record.value(), AircraftEvent.class);
            return event != null && record.key().equals(event.icao24()) ? event : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static long emitWallMs(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader(EMIT_WALL_MS_HEADER);
        if (header != null) {
            try {
                return Long.parseLong(new String(header.value(), StandardCharsets.UTF_8));
            } catch (NumberFormatException e) {
                return record.timestamp();
            }
        }
        return record.timestamp();
    }

    private static EventView toView(AircraftEvent event) {
        String eventId =
                event.eventId() != null
                        ? event.eventId()
                        : AircraftEvent.eventId(event.type(), event.icao24(), event.tsEventMs());
        JsonNode details =
                event.details() == null ? null : Json.mapper().valueToTree(event.details());
        return new EventView(
                eventId,
                event.type().name(),
                event.icao24(),
                event.callsign(),
                event.tsEventMs(),
                event.lat(),
                event.lon(),
                event.airportIcao(),
                details);
    }

    private void recordMetrics(InvestigationResult result) {
        EventAnalysis analysis = result.analysis();
        metrics.investigation(
                result.storable() ? analysis.status().name().toLowerCase() : "llm_error");
        if (analysis.tokensIn() != null && analysis.tokensOut() != null) {
            metrics.tokens(analysis.tokensIn(), analysis.tokensOut());
        }
        if (result.outcome() != null) {
            result.outcome().toolCalls().forEach(call -> metrics.toolCall(call.tool()));
            result.outcome()
                    .violations()
                    .forEach(v -> metrics.validationFailure(v.code().name().toLowerCase()));
        }
    }

    private void save(EventAnalysis analysis) {
        for (int attempt = 1; attempt <= saveAttempts; attempt++) {
            AnalysisSaveResult saved;
            try {
                saved = writer.save(analysis);
            } catch (AnalysisStoreUnavailableException e) {
                metrics.investigationSkipped("store_unavailable");
                log.warn(
                        "agent_investigate status=store_unavailable event_id={}",
                        analysis.eventId());
                return;
            }
            if (saved == AnalysisSaveResult.SAVED) {
                return;
            }
            if (saved == AnalysisSaveResult.ALREADY_EXISTS) {
                metrics.investigationSkipped("already_exists");
                return;
            }
            if (attempt == saveAttempts || !pause()) {
                metrics.investigationSkipped("event_not_found");
                log.warn(
                        "agent_investigate status=event_not_found event_id={}", analysis.eventId());
                return;
            }
        }
    }

    private boolean pause() {
        try {
            Thread.sleep(saveRetryDelayMs);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
