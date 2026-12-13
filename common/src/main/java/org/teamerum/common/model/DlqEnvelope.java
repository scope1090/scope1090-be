package org.teamerum.common.model;

import java.util.Objects;

public record DlqEnvelope(
        int schemaVersion,
        DlqReason reason,
        String detail,
        String sourceTopic,
        int sourcePartition,
        long sourceOffset,
        String originalValue,
        long failedAtStreamMs) {

    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_ORIGINAL_LENGTH = 4096;

    public DlqEnvelope {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(sourceTopic, "sourceTopic");
    }

    public static DlqEnvelope of(
            DlqReason reason,
            String detail,
            String sourceTopic,
            int sourcePartition,
            long sourceOffset,
            String originalValue,
            long failedAtStreamMs) {
        return new DlqEnvelope(
                SCHEMA_VERSION,
                reason,
                detail,
                sourceTopic,
                sourcePartition,
                sourceOffset,
                truncate(originalValue),
                failedAtStreamMs);
    }

    private static String truncate(String value) {
        if (value == null || value.length() <= MAX_ORIGINAL_LENGTH) {
            return value;
        }
        int end = MAX_ORIGINAL_LENGTH;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }
}
