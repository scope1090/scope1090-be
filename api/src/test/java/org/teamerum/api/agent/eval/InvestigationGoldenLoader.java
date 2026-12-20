package org.teamerum.api.agent.eval;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.teamerum.api.agent.investigate.InvestigationRequest;
import org.teamerum.api.event.EventView;
import org.teamerum.common.Json;
import org.yaml.snakeyaml.Yaml;

public final class InvestigationGoldenLoader {

    public record InvestigationCase(GoldenCase golden, EventView event) {}

    private InvestigationGoldenLoader() {}

    public static List<InvestigationCase> load(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parse(new Yaml().load(reader));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static List<InvestigationCase> load(String yaml) {
        return parse(new Yaml().load(yaml));
    }

    private static List<InvestigationCase> parse(Object root) {
        if (!(root instanceof Map<?, ?> map) || !(map.get("cases") instanceof List<?> cases)) {
            throw new GoldenFormatException("최상위에 cases 목록이 있어야 합니다");
        }
        List<Object> converted = new ArrayList<>();
        List<EventView> events = new ArrayList<>();
        for (int i = 0; i < cases.size(); i++) {
            String at = "cases[" + i + "]";
            if (!(cases.get(i) instanceof Map<?, ?> item)) {
                throw new GoldenFormatException(at + "는 객체여야 합니다");
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            item.forEach((key, value) -> copy.put(String.valueOf(key), value));
            EventView event = event(at, copy.remove("event"));
            copy.put("question", question(at, event));
            converted.add(copy);
            events.add(event);
        }
        List<GoldenCase> goldens = GoldenCaseLoader.parse(Map.of("cases", converted));
        List<InvestigationCase> result = new ArrayList<>();
        for (int i = 0; i < goldens.size(); i++) {
            result.add(new InvestigationCase(goldens.get(i), events.get(i)));
        }
        return List.copyOf(result);
    }

    private static String question(String at, EventView event) {
        try {
            return InvestigationRequest.text(event);
        } catch (IllegalArgumentException e) {
            throw new GoldenFormatException(at + ".event: " + e.getMessage());
        }
    }

    private static EventView event(String at, Object raw) {
        if (!(raw instanceof Map<?, ?> event)) {
            throw new GoldenFormatException(at + ".event는 객체여야 합니다");
        }
        String type = text(at, event, "type");
        String icao24 = text(at, event, "icao24");
        Object callsign = event.get("callsign");
        if (!(event.get("seconds_ago") instanceof Number secondsAgo)
                || secondsAgo.longValue() < 0) {
            throw new GoldenFormatException(at + ".event.seconds_ago는 0 이상의 숫자여야 합니다");
        }
        long tsEventMs = EvalFixture.STREAM_NOW_MS - secondsAgo.longValue() * 1000;
        return new EventView(
                type + ":" + icao24 + ":" + tsEventMs,
                type,
                icao24,
                callsign == null ? null : callsign.toString(),
                tsEventMs,
                null,
                null,
                null,
                Json.mapper().createObjectNode());
    }

    private static String text(String at, Map<?, ?> map, String key) {
        if (!(map.get(key) instanceof String value) || value.isBlank()) {
            throw new GoldenFormatException(at + ".event." + key + "는 비어 있지 않은 문자열이어야 합니다");
        }
        return value;
    }
}
