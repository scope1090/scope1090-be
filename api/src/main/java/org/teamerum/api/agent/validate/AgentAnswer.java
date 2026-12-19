package org.teamerum.api.agent.validate;

import java.util.List;

public record AgentAnswer(
        String answer,
        List<Claim> claims,
        Long factsAsOfStreamMs,
        String confidenceNote,
        List<String> toolCalls) {

    public record Claim(String field, Object value, String sourceCallId) {}
}
