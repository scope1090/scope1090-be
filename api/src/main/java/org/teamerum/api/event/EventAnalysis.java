package org.teamerum.api.event;

import java.util.Objects;
import tools.jackson.databind.JsonNode;

public record EventAnalysis(
        String eventId,
        String summary,
        JsonNode claims,
        String model,
        Integer tokensIn,
        Integer tokensOut,
        AnalysisStatus status,
        long createdMs) {

    public EventAnalysis {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(claims, "claims");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(status, "status");
    }
}
