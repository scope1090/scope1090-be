package org.teamerum.api.adapter.out.redis;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.common.Json;
import org.teamerum.common.model.AircraftState;

@Component
public class RedisAircraftReader implements AircraftReader {

    private static final String STATE_KEY_PREFIX = "ac:";
    private static final List<String> REQUIRED =
            List.of(
                    "schema_version",
                    "icao24",
                    "lat",
                    "lon",
                    "ts_event_ms",
                    "ts_ingest_ms",
                    "first_seen_ms");

    private final StringRedisTemplate redis;

    public RedisAircraftReader(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Optional<AircraftState> find(String icao24) {
        Map<String, String> fields;
        try {
            fields = redis.<String, String>opsForHash().entries(STATE_KEY_PREFIX + icao24);
        } catch (DataAccessException e) {
            throw new AircraftStoreUnavailableException(e);
        }
        if (fields.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(restore(icao24, fields));
    }

    /** 문자열 해시를 상태로 복원. 원시 타입 필드의 기본값 대체를 막기 위한 필수 키 선검사 */
    private static AircraftState restore(String icao24, Map<String, String> fields) {
        for (String field : REQUIRED) {
            String value = fields.get(field);
            if (value == null || value.isBlank()) {
                throw new CorruptAircraftStateException(
                        "missing field " + field + " in " + icao24, null);
            }
        }
        if (!icao24.equals(fields.get("icao24"))) {
            throw new CorruptAircraftStateException("icao24 mismatch in " + icao24, null);
        }
        Map<String, Object> typed = new HashMap<>(fields);
        String flags = fields.getOrDefault("flags", "");
        List<String> flagNames = List.of();
        if (!flags.isEmpty()) {
            flagNames = List.of(flags.split(","));
        }
        typed.put("flags", flagNames);
        try {
            return Json.mapper().convertValue(typed, AircraftState.class);
        } catch (RuntimeException e) {
            throw new CorruptAircraftStateException("unreadable state of " + icao24, e);
        }
    }
}
