package org.teamerum.api.adapter.out.redis;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.Metrics;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.connection.RedisPipelineException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.BoundingBox;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Component;
import org.teamerum.api.port.AircraftReader;
import org.teamerum.api.port.AircraftStoreUnavailableException;
import org.teamerum.api.port.CorruptAircraftStateException;
import org.teamerum.common.Json;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

@Component
public class RedisAircraftReader implements AircraftReader {

    private static final Logger log = LoggerFactory.getLogger(RedisAircraftReader.class);
    private static final String STATE_KEY_PREFIX = "ac:";
    private static final String GEO_KEY = "geo:aircraft";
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

    @Override
    public List<AircraftState> findIn(Bbox bbox) {
        Set<String> ids = new LinkedHashSet<>();
        List<Object> hashes;
        int corrupt = 0;
        try {
            for (SearchBox box : SearchBox.covering(bbox)) {
                ids.addAll(search(box));
            }
            if (ids.isEmpty()) {
                return List.of();
            }
            try {
                hashes = readAll(ids);
            } catch (RedisPipelineException e) {
                List<String> nonHash = nonHashKeys(ids);
                if (nonHash.isEmpty()) {
                    throw e;
                }
                log.error("항공기 상태 키의 타입 오류로 목록에서 제외: icao24={}", nonHash);
                corrupt = nonHash.size();
                nonHash.forEach(ids::remove);
                hashes = List.of();
                if (!ids.isEmpty()) {
                    hashes = readAll(ids);
                }
            }
        } catch (DataAccessException e) {
            throw new AircraftStoreUnavailableException(e);
        }
        List<AircraftState> states = new ArrayList<>();
        int i = 0;
        for (String icao24 : ids) {
            @SuppressWarnings("unchecked")
            var fields = (Map<String, String>) hashes.get(i++);
            if (fields == null || fields.isEmpty()) {
                continue;
            }
            try {
                states.add(restore(icao24, fields));
            } catch (CorruptAircraftStateException e) {
                corrupt++;
                log.error("항공기 상태 복원 실패로 목록에서 제외: icao24={}", icao24, e);
            }
        }
        if (states.isEmpty() && corrupt > 0) {
            throw new CorruptAircraftStateException(
                    "all " + corrupt + " aircraft states unreadable", null);
        }
        return states;
    }

    private List<String> search(SearchBox box) {
        var results =
                redis.opsForGeo()
                        .search(
                                GEO_KEY,
                                GeoReference.fromCoordinate(box.lon(), box.lat()),
                                new BoundingBox(box.widthKm(), box.heightKm(), Metrics.KILOMETERS),
                                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs());
        if (results == null) {
            return List.of();
        }
        return results.getContent().stream().map(result -> result.getContent().getName()).toList();
    }

    private List<Object> readAll(Set<String> ids) {
        return redis.executePipelined(
                new SessionCallback<Object>() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <K, V> Object execute(RedisOperations<K, V> operations) {
                        var hash = ((RedisOperations<String, String>) operations).opsForHash();
                        ids.forEach(icao24 -> hash.entries(STATE_KEY_PREFIX + icao24));
                        return null;
                    }
                });
    }

    private List<String> nonHashKeys(Set<String> ids) {
        List<Object> types =
                redis.executePipelined(
                        new SessionCallback<Object>() {
                            @Override
                            @SuppressWarnings("unchecked")
                            public <K, V> Object execute(RedisOperations<K, V> operations) {
                                var keys = (RedisOperations<String, String>) operations;
                                ids.forEach(icao24 -> keys.type(STATE_KEY_PREFIX + icao24));
                                return null;
                            }
                        });
        List<String> nonHash = new ArrayList<>();
        int i = 0;
        for (String icao24 : ids) {
            Object type = types.get(i++);
            if (type != DataType.HASH && type != DataType.NONE) {
                nonHash.add(icao24);
            }
        }
        return nonHash;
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
