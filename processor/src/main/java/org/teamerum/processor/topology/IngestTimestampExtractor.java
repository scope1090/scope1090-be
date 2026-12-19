package org.teamerum.processor.topology;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

public class IngestTimestampExtractor implements TimestampExtractor {

    static final String FIELD = "ts_ingest_ms";

    private final long maxIngestJumpMs;

    public IngestTimestampExtractor() {
        this(Long.MAX_VALUE);
    }

    public IngestTimestampExtractor(long maxIngestJumpMs) {
        if (maxIngestJumpMs <= 0) {
            throw new IllegalArgumentException("maxIngestJumpMs must be > 0");
        }
        this.maxIngestJumpMs = maxIngestJumpMs;
    }

    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        String json = toText(record.value());
        if (json != null) {
            try {
                JsonNode node = Json.mapper().readTree(json).path(FIELD);
                if (node.isIntegralNumber() && node.longValue() > 0) {
                    return guard(node.longValue(), partitionTime);
                }
            } catch (RuntimeException e) {
                // 읽을 수 없는 값은 아래 대체 값 사용
            }
        }
        return record.timestamp();
    }

    private long guard(long ingestMs, long partitionTime) {
        if (partitionTime > 0 && ingestMs - partitionTime > maxIngestJumpMs) {
            return partitionTime;
        }
        return ingestMs;
    }

    private static String toText(Object value) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return null;
    }
}
