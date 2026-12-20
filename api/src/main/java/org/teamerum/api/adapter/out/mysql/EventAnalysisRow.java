package org.teamerum.api.adapter.out.mysql;

import org.teamerum.api.event.EventAnalysis;
import org.teamerum.common.Json;

public record EventAnalysisRow(
        String eventId,
        String summary,
        String claims,
        String model,
        Integer tokensIn,
        Integer tokensOut,
        String status,
        long createdMs) {

    static EventAnalysisRow from(EventAnalysis analysis) {
        return new EventAnalysisRow(
                analysis.eventId(),
                analysis.summary(),
                Json.toJson(analysis.claims()),
                analysis.model(),
                analysis.tokensIn(),
                analysis.tokensOut(),
                analysis.status().name(),
                analysis.createdMs());
    }
}
