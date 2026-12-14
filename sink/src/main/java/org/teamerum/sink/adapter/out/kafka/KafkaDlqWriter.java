package org.teamerum.sink.adapter.out.kafka;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.teamerum.common.Json;
import org.teamerum.common.model.DlqEnvelope;
import org.teamerum.common.model.Topics;
import org.teamerum.sink.port.DlqWriter;

@Component
public class KafkaDlqWriter implements DlqWriter {

    private static final Logger log = LoggerFactory.getLogger(KafkaDlqWriter.class);

    private final KafkaTemplate<String, String> kafka;

    public KafkaDlqWriter(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void write(List<DlqEnvelope> envelopes) {
        try {
            CompletableFuture<?>[] sends =
                    envelopes.stream()
                            .map(envelope -> kafka.send(Topics.DLQ, Json.toJson(envelope)))
                            .toArray(CompletableFuture<?>[]::new);
            CompletableFuture.allOf(sends).join();
        } catch (RuntimeException e) {
            log.warn("DLQ 발행 실패: count={} error={}", envelopes.size(), e.toString());
            throw e;
        }
    }
}
