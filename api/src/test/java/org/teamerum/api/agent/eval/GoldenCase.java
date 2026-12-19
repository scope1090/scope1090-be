package org.teamerum.api.agent.eval;

import java.util.List;
import java.util.Map;

public record GoldenCase(
        String id,
        String category,
        String question,
        List<ExpectedTool> expectedTools,
        List<ExpectedValue> expectedValues,
        double tolerance) {

    public record ExpectedTool(String name, Map<String, Object> args) {}

    public record ExpectedValue(String field, Object value) {}
}
