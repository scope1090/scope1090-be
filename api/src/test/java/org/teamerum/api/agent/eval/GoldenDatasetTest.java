package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.teamerum.api.agent.llm.ToolDefinition;
import org.teamerum.api.agent.tool.ToolRegistry;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.api.agent.tool.ToolStatus;
import org.teamerum.common.Json;

class GoldenDatasetTest {

    private static final Path GOLDEN = Path.of("../testdata/agent-golden.yaml");
    private static final long DAY_MS = 24 * 60 * 60 * 1000L;
    private static final long HOUR_MS = 60 * 60 * 1000L;

    @TempDir static Path dir;

    private static List<GoldenCase> cases;
    private static ToolRegistry registry;

    @BeforeAll
    static void load() {
        cases = GoldenCaseLoader.load(GOLDEN);
        registry = EvalFixture.create(dir).registry();
    }

    @Test
    void 질문이_30개_이상이다() {
        assertThat(cases).hasSizeGreaterThanOrEqualTo(30);
    }

    @Test
    void 필수_범주를_모두_포함한다() {
        Set<String> categories =
                cases.stream().map(GoldenCase::category).collect(Collectors.toSet());

        assertThat(categories)
                .contains(
                        "area",
                        "search",
                        "detail",
                        "track",
                        "airport",
                        "events",
                        "no_data",
                        "invalid",
                        "stale",
                        "injection");
    }

    @Test
    void 기대_도구와_인자_이름이_도구_정의에_있다() {
        Map<String, Set<String>> properties = new LinkedHashMap<>();
        for (ToolDefinition definition : registry.definitions()) {
            Map<?, ?> props = (Map<?, ?>) definition.inputSchema().get("properties");
            Set<String> names = new HashSet<>();
            props.keySet().forEach(key -> names.add(String.valueOf(key)));
            properties.put(definition.name(), names);
        }

        for (GoldenCase golden : cases) {
            for (GoldenCase.ExpectedTool tool : golden.expectedTools()) {
                assertThat(properties).as(golden.id()).containsKey(tool.name());
                assertThat(properties.get(tool.name()))
                        .as(golden.id())
                        .containsAll(tool.args().keySet());
            }
        }
    }

    @Test
    void 기대값은_도구를_도구_결과로_재현할_수_있다() {
        List<String> problems = new ArrayList<>();
        for (GoldenCase golden : cases) {
            if (golden.expectedValues().isEmpty()) {
                continue;
            }
            if (golden.expectedTools().isEmpty()) {
                problems.add(golden.id() + ": 기대값이 있는데 기대 도구가 없다");
                continue;
            }
            List<Object> trees = new ArrayList<>();
            int index = 0;
            for (GoldenCase.ExpectedTool tool : golden.expectedTools()) {
                ToolResult<?> result =
                        registry.execute(
                                golden.id() + "-" + index++, tool.name(), withDefaults(tool));
                if (result.status() == ToolStatus.OK) {
                    trees.add(Json.mapper().convertValue(result.data(), Object.class));
                }
            }
            if (trees.isEmpty()) {
                problems.add(golden.id() + ": 기대값이 있는데 도구 결과가 ok가 아니다");
                continue;
            }
            for (GoldenCase.ExpectedValue expected : golden.expectedValues()) {
                boolean found =
                        trees.stream()
                                .anyMatch(tree ->
                                        contains(
                                                tree,
                                                expected.field(),
                                                expected.value(),
                                                golden.tolerance()));
                if (!found) {
                    problems.add(
                            golden.id()
                                    + ": "
                                    + expected.field()
                                    + "="
                                    + expected.value()
                                    + " 를 도구 결과에서 찾을 수 없다");
                }
            }
        }

        assertThat(problems).isEmpty();
    }

    @Test
    void 기대값이_없는_케이스는_ok_결과를_기대하지_않는_범주만_있다() {
        List<String> problems = new ArrayList<>();
        for (GoldenCase golden : cases) {
            boolean failureCategory =
                    golden.category().equals("no_data") || golden.category().equals("invalid");
            if (!failureCategory) {
                continue;
            }
            assertThat(golden.expectedValues()).as(golden.id()).isEmpty();
            int index = 0;
            for (GoldenCase.ExpectedTool tool : golden.expectedTools()) {
                ToolResult<?> result =
                        registry.execute(
                                golden.id() + "-" + index++, tool.name(), withDefaults(tool));
                ToolStatus expected =
                        golden.category().equals("no_data")
                                ? ToolStatus.NO_DATA
                                : ToolStatus.INVALID_INPUT;
                if (result.status() != expected && result.status() != ToolStatus.INVALID_INPUT) {
                    problems.add(
                            golden.id() + ": 상태 " + result.status() + " (기대 " + expected + ")");
                }
            }
        }

        assertThat(problems).isEmpty();
    }

    private static Map<String, Object> withDefaults(GoldenCase.ExpectedTool tool) {
        Map<String, Object> args = new LinkedHashMap<>(tool.args());
        long now = EvalFixture.STREAM_NOW_MS;
        if (tool.name().equals("get_events")) {
            args.putIfAbsent("from_ms", now - DAY_MS);
            args.putIfAbsent("to_ms", now);
        }
        if (tool.name().equals("get_track_summary")) {
            args.putIfAbsent("from_ms", now - HOUR_MS);
            args.putIfAbsent("to_ms", now);
        }
        return args;
    }

    private static boolean contains(Object node, String field, Object expected, double tolerance) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (field.equals(entry.getKey()) && same(expected, entry.getValue(), tolerance)) {
                    return true;
                }
                if (contains(entry.getValue(), field, expected, tolerance)) {
                    return true;
                }
            }
        } else if (node instanceof List<?> list) {
            for (Object item : list) {
                if (contains(item, field, expected, tolerance)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean same(Object expected, Object actual, double tolerance) {
        if (expected instanceof Number e && actual instanceof Number a) {
            return Math.abs(e.doubleValue() - a.doubleValue()) <= tolerance + 1e-9;
        }
        return expected.equals(actual);
    }
}
