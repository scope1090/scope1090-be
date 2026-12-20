package org.teamerum.api.agent.eval;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class GoldenSelection {

    private GoldenSelection() {}

    public static List<GoldenCase> select(List<GoldenCase> cases, String ids) {
        if (ids == null || ids.isBlank()) {
            return cases;
        }
        Set<String> wanted =
                Arrays.stream(ids.split(","))
                        .map(String::trim)
                        .filter(id -> !id.isEmpty())
                        .collect(Collectors.toCollection(HashSet::new));
        Set<String> known = cases.stream().map(GoldenCase::id).collect(Collectors.toSet());
        Set<String> unknown = new HashSet<>(wanted);
        unknown.removeAll(known);
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException(
                    "골든셋에 없는 케이스 id: " + unknown.stream().sorted().toList());
        }
        return cases.stream().filter(golden -> wanted.contains(golden.id())).toList();
    }
}
