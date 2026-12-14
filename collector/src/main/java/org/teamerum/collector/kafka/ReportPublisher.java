package org.teamerum.collector.kafka;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.Topics;

/** AircraftReport를 aircraft.raw로.키는 icao24 */
@Component
public class ReportPublisher {

    private static final Logger log = LoggerFactory.getLogger(ReportPublisher.class);
    private static final String HEADER_EMIT_WALL_MS = "emit_wall_ms";
    private static final String HEADER_SCHEMA_VERSION = "schema_version";

    private final KafkaTemplate<String, String> kafka;
    private final Clock clock;

    public ReportPublisher(KafkaTemplate<String, String> kafka, Clock clock) {
        this.kafka = kafka;
        this.clock = clock;
    }

    /**
     * @return 전송을 요청한 건수(직렬화·요청 단계에서 실패한 건은 제외).
     */
    public int publish(List<AircraftReport> reports) {
        int requested = 0;
        for (AircraftReport report : reports) {
            try {
                String value = Json.toJson(report);
                ProducerRecord<String, String> record =
                        new ProducerRecord<>(Topics.RAW, report.icao24(), value);
                record.headers()
                        .add(HEADER_EMIT_WALL_MS, utf8(clock.millis()))
                        .add(HEADER_SCHEMA_VERSION, utf8(AircraftReport.SCHEMA_VERSION));
                kafka.send(record)
                        .whenComplete((result, error) -> {
                            if (error != null) {
                                log.warn(
                                        "send failed icao24={}: {}",
                                        report.icao24(),
                                        error.toString());
                            }
                        });
                requested++;
            } catch (RuntimeException e) {
                log.warn("publish skipped icao24={}: {}", report.icao24(), e.toString());
            }
        }
        return requested;
    }

    private static byte[] utf8(long value) {
        return Long.toString(value).getBytes(StandardCharsets.UTF_8);
    }
}
