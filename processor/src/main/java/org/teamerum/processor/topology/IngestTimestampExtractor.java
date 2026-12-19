package org.teamerum.processor.topology;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

public class IngestTimestampExtractor implements TimestampExtractor {

    static final String FIELD = "ts_ingest_ms";

    private static final Logger log = LoggerFactory.getLogger(IngestTimestampExtractor.class);

    private final long maxIngestJumpMs;
    private final Runnable onClamped;

    public IngestTimestampExtractor() {
        this(Long.MAX_VALUE);
    }

    public IngestTimestampExtractor(long maxIngestJumpMs) {
        this(maxIngestJumpMs, () -> {});
    }

    public IngestTimestampExtractor(long maxIngestJumpMs, Runnable onClamped) {
        if (maxIngestJumpMs <= 0) {
            throw new IllegalArgumentException("maxIngestJumpMs must be > 0");
        }
        this.maxIngestJumpMs = maxIngestJumpMs;
        this.onClamped = onClamped;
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
            log.warn(
                    "ts_ingest_ms가 파티션 시각보다 너무 앞서 파티션 시각을 씀: ts_ingest_ms={} partitionTime={}",
                    ingestMs,
                    partitionTime);
            onClamped.run();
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
