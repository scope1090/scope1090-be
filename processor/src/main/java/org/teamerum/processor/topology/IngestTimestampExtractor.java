package org.teamerum.processor.topology;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;
import org.teamerum.common.Json;
import tools.jackson.databind.JsonNode;

public class IngestTimestampExtractor implements TimestampExtractor {

    static final String FIELD = "ts_ingest_ms";

    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        String json = toText(record.value());
        if (json != null) {
            try {
                JsonNode node = Json.mapper().readTree(json).path(FIELD);
                if (node.isIntegralNumber() && node.longValue() > 0) {
                    return node.longValue();
                }
            } catch (RuntimeException e) {
                // 읽을 수 없는 값은 아래 대체 값 사용
            }
        }
        return record.timestamp();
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
