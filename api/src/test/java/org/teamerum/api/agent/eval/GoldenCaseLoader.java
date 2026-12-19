package org.teamerum.api.agent.eval;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.Yaml;

public final class GoldenCaseLoader {

    private GoldenCaseLoader() {}

    public static List<GoldenCase> load(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parse(new Yaml().load(reader));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static List<GoldenCase> load(String yaml) {
        return parse(new Yaml().load(yaml));
    }

    private static List<GoldenCase> parse(Object root) {
        if (!(root instanceof Map<?, ?> map) || !(map.get("cases") instanceof List<?> cases)) {
            throw new GoldenFormatException("최상위에 cases 목록이 있어야 합니다");
        }
        List<GoldenCase> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < cases.size(); i++) {
            GoldenCase golden = parseCase("cases[" + i + "]", cases.get(i));
            if (!ids.add(golden.id())) {
                throw new GoldenFormatException("cases[" + i + "]: id가 중복됩니다: " + golden.id());
            }
            result.add(golden);
        }
        return List.copyOf(result);
    }

    private static GoldenCase parseCase(String at, Object raw) {
        Map<String, Object> item = object(at, raw);
        String id = requiredString(at, item, "id");
        String question = requiredString(at, item, "question");
        Object category = item.get("category");
        return new GoldenCase(
                id,
                category == null ? "" : category.toString(),
                question,
                tools(at, item.get("expected_tools")),
                values(at, item.get("expected_values")),
                tolerance(at, item.get("tolerance")));
    }

    private static List<GoldenCase.ExpectedTool> tools(String at, Object raw) {
        List<GoldenCase.ExpectedTool> tools = new ArrayList<>();
        for (Object entry : list(at + ".expected_tools", raw)) {
            String path = at + ".expected_tools";
            Map<String, Object> tool = object(path, entry);
            String name = requiredString(path, tool, "name");
            Object args = tool.get("args");
            Map<String, Object> argMap = args == null ? Map.of() : object(path + ".args", args);
            tools.add(new GoldenCase.ExpectedTool(name, Map.copyOf(argMap)));
        }
        return List.copyOf(tools);
    }

    private static List<GoldenCase.ExpectedValue> values(String at, Object raw) {
        List<GoldenCase.ExpectedValue> values = new ArrayList<>();
        for (Object entry : list(at + ".expected_values", raw)) {
            String path = at + ".expected_values";
            Map<String, Object> value = object(path, entry);
            String field = requiredString(path, value, "field");
            Object expected = value.get("value");
            if (!(expected instanceof Number
                    || expected instanceof String
                    || expected instanceof Boolean)) {
                throw new GoldenFormatException(
                        path + ": " + field + "의 value는 숫자, 문자열, 불리언 중 하나여야 합니다");
            }
            values.add(new GoldenCase.ExpectedValue(field, expected));
        }
        return List.copyOf(values);
    }

    private static double tolerance(String at, Object raw) {
        if (raw == null) {
            return 0;
        }
        if (!(raw instanceof Number number) || number.doubleValue() < 0) {
            throw new GoldenFormatException(at + ".tolerance는 0 이상의 숫자여야 합니다");
        }
        return number.doubleValue();
    }

    private static List<?> list(String at, Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new GoldenFormatException(at + "는 목록이어야 합니다");
        }
        return list;
    }

    private static Map<String, Object> object(String at, Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new GoldenFormatException(at + "는 객체여야 합니다");
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, value) -> copy.put(String.valueOf(key), value));
        return copy;
    }

    private static String requiredString(String at, Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new GoldenFormatException(at + "." + key + "는 비어 있지 않은 문자열이어야 합니다");
        }
        return text;
    }
}
