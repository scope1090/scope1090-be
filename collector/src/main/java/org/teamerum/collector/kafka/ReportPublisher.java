package org.teamerum.collector.kafka;

import java.util.List;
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

    private final KafkaTemplate<String, String> kafka;

    public ReportPublisher(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    /**
     * @return 전송을 요청한 건수(직렬화·요청 단계에서 실패한 건은 제외).
     */
    public int publish(List<AircraftReport> reports) {
        int requested = 0;
        for (AircraftReport report : reports) {
            try {
                String value = Json.toJson(report);
                kafka.send(Topics.RAW, report.icao24(), value)
                        .whenComplete(
                                (result, error) -> {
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
}
