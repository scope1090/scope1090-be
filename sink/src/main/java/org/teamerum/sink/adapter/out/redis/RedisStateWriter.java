package org.teamerum.sink.adapter.out.redis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;
import org.teamerum.sink.port.StateChange;
import org.teamerum.sink.port.StateWriter;
import tools.jackson.databind.JsonNode;

/** 최신 상태를 ac:{icao24}, geo:aircraft, seen:aircraft에 저장한다 (SPEC 9.4.1). */
@Component
public class RedisStateWriter implements StateWriter {

    static final String GEO_KEY = "geo:aircraft";
    static final String SEEN_KEY = "seen:aircraft";
    private static final String STATE_KEY_PREFIX = "ac:";
    private static final double MAX_GEO_LAT = 85;

    private final StringRedisTemplate redis;
    private final byte[] upsertScript = load("redis/upsert-state.lua");

    public RedisStateWriter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void write(List<StateChange> changes) {
        if (changes.isEmpty()) {
            return;
        }
        // 파이프라인 안에서는 NOSCRIPT를 받아 다시 보낼 수 없으므로 배치마다 먼저 적재한다.
        String sha =
                redis.execute(
                        (RedisCallback<String>)
                                connection ->
                                        connection.scriptingCommands().scriptLoad(upsertScript));
        redis.executePipelined(
                (RedisCallback<Object>)
                        connection -> {
                            for (StateChange change : changes) {
                                if (change.isRemoval()) {
                                    remove(connection, change.icao24());
                                } else {
                                    upsert(connection, sha, change.state());
                                }
                            }
                            return null;
                        });
    }

    private void upsert(RedisConnection connection, String sha, AircraftState state) {
        List<String> args = new ArrayList<>();
        args.add(STATE_KEY_PREFIX + state.icao24());
        args.add(GEO_KEY);
        args.add(SEEN_KEY);
        args.add(Long.toString(state.tsEventMs()));
        args.add(state.icao24());
        args.add(Double.toString(state.lon()));
        args.add(Double.toString(state.lat()));
        args.add(Math.abs(state.lat()) > MAX_GEO_LAT ? "0" : "1");
        addFields(args, state);
        connection.scriptingCommands().evalSha(sha, ReturnType.INTEGER, 3, bytes(args));
    }

    private void remove(RedisConnection connection, String icao24) {
        byte[] member = icao24.getBytes(StandardCharsets.UTF_8);
        connection.keyCommands().del((STATE_KEY_PREFIX + icao24).getBytes(StandardCharsets.UTF_8));
        connection.zSetCommands().zRem(GEO_KEY.getBytes(StandardCharsets.UTF_8), member);
        connection.zSetCommands().zRem(SEEN_KEY.getBytes(StandardCharsets.UTF_8), member);
    }

    /** 필드명은 snake_case, null 필드는 넣지 않고 flags는 쉼표로 잇는다. */
    private static void addFields(List<String> args, AircraftState state) {
        for (var field : Json.mapper().valueToTree(state).properties()) {
            JsonNode value = field.getValue();
            args.add(field.getKey());
            args.add(
                    value.isArray()
                            ? value.valueStream()
                                    .map(JsonNode::asString)
                                    .collect(Collectors.joining(","))
                            : value.asString());
        }
    }

    private static byte[][] bytes(List<String> values) {
        return values.stream()
                .map(value -> value.getBytes(StandardCharsets.UTF_8))
                .toArray(byte[][]::new);
    }

    private static byte[] load(String path) {
        try {
            return new ClassPathResource(path).getContentAsByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
