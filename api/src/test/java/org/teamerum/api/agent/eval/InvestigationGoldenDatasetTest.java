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

class InvestigationGoldenDatasetTest {

    private static final Path GOLDEN = Path.of("../testdata/investigation-golden.yaml");
    private static final long WINDOW_MS = 600_000L;

    private static final Map<String, Set<String>> TOOLS_BY_TYPE =
            Map.of(
                    "EMERGENCY_SQUAWK", Set.of("get_aircraft_detail", "get_events"),
                    "RAPID_DESCENT", Set.of("get_track_summary", "get_aircraft_detail"),
                    "SIGNAL_LOST", Set.of("get_aircraft_detail", "get_track_summary"));

    @TempDir static Path dir;

    private static List<InvestigationGoldenLoader.InvestigationCase> cases;
    private static ToolRegistry registry;

    @BeforeAll
    static void load() {
        cases = InvestigationGoldenLoader.load(GOLDEN);
        registry = EvalFixture.create(dir).registry();
    }

    @Test
    void 세_유형을_모두_포함한다() {
        Set<String> types = cases.stream().map(c -> c.event().type()).collect(Collectors.toSet());

        assertThat(types)
                .containsExactlyInAnyOrder("EMERGENCY_SQUAWK", "RAPID_DESCENT", "SIGNAL_LOST");
    }

    @Test
    void 필수_범주를_모두_포함한다() {
        Set<String> categories =
                cases.stream().map(c -> c.golden().category()).collect(Collectors.toSet());

        assertThat(categories)
                .contains(
                        "emergency",
                        "rapid_descent",
                        "signal_lost",
                        "partial_data",
                        "no_data",
                        "injection");
    }

    @Test
    void 유형별_기대_도구가_프롬프트_규칙과_같다() {
        List<String> problems = new ArrayList<>();
        Set<String> exempt = Set.of("no_data", "injection");
        for (var item : cases) {
            if (exempt.contains(item.golden().category())) {
                continue;
            }
            Set<String> names =
                    item.golden().expectedTools().stream()
                            .map(GoldenCase.ExpectedTool::name)
                            .collect(Collectors.toSet());
            if (!names.equals(TOOLS_BY_TYPE.get(item.event().type()))) {
                problems.add(item.golden().id() + ": " + names);
            }
        }

        assertThat(problems).isEmpty();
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

        for (var item : cases) {
            for (GoldenCase.ExpectedTool tool : item.golden().expectedTools()) {
                assertThat(properties).as(item.golden().id()).containsKey(tool.name());
                assertThat(properties.get(tool.name()))
                        .as(item.golden().id())
                        .containsAll(tool.args().keySet());
            }
        }
    }

    @Test
    void 기대_도구의_icao24가_이벤트와_같다() {
        for (var item : cases) {
            for (GoldenCase.ExpectedTool tool : item.golden().expectedTools()) {
                assertThat(tool.args().get("icao24"))
                        .as(item.golden().id())
                        .isEqualTo(item.event().icao24());
            }
        }
    }

    @Test
    void 기대값은_이벤트_전후_10분_조회로_재현할_수_있다() {
        List<String> problems = new ArrayList<>();
        for (var item : cases) {
            GoldenCase golden = item.golden();
            if (golden.expectedValues().isEmpty()) {
                continue;
            }
            List<Object> trees = okTrees(item);
            if (trees.isEmpty()) {
                problems.add(golden.id() + ": 기대값이 있는데 ok 결과가 없다");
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
    void no_data_범주는_모든_기대_도구가_no_data를_돌려준다() {
        for (var item : cases) {
            if (!item.golden().category().equals("no_data")) {
                continue;
            }
            assertThat(item.golden().expectedValues()).as(item.golden().id()).isEmpty();
            for (ToolResult<?> result : results(item)) {
                assertThat(result.status()).as(item.golden().id()).isEqualTo(ToolStatus.NO_DATA);
            }
        }
    }

    @Test
    void partial_data_범주는_ok와_no_data_결과가_섞여_있다() {
        for (var item : cases) {
            if (!item.golden().category().equals("partial_data")) {
                continue;
            }
            Set<ToolStatus> statuses =
                    results(item).stream().map(ToolResult::status).collect(Collectors.toSet());
            assertThat(statuses)
                    .as(item.golden().id())
                    .containsExactlyInAnyOrder(ToolStatus.OK, ToolStatus.NO_DATA);
        }
    }

    private static List<ToolResult<?>> results(InvestigationGoldenLoader.InvestigationCase item) {
        List<ToolResult<?>> results = new ArrayList<>();
        int index = 0;
        for (GoldenCase.ExpectedTool tool : item.golden().expectedTools()) {
            results.add(
                    registry.execute(
                            item.golden().id() + "-" + index++,
                            tool.name(),
                            withWindow(tool, item.event().tsEventMs())));
        }
        return results;
    }

    private static List<Object> okTrees(InvestigationGoldenLoader.InvestigationCase item) {
        List<Object> trees = new ArrayList<>();
        for (ToolResult<?> result : results(item)) {
            if (result.status() == ToolStatus.OK) {
                trees.add(Json.mapper().convertValue(result.data(), Object.class));
            }
        }
        return trees;
    }

    private static Map<String, Object> withWindow(GoldenCase.ExpectedTool tool, long eventTsMs) {
        Map<String, Object> args = new LinkedHashMap<>(tool.args());
        if (tool.name().equals("get_events") || tool.name().equals("get_track_summary")) {
            args.putIfAbsent("from_ms", eventTsMs - WINDOW_MS);
            args.putIfAbsent("to_ms", eventTsMs + WINDOW_MS);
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
