package org.teamerum.processor.topology;

import org.teamerum.common.Json;
import org.teamerum.processor.domain.TrackContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

public final class TrackContextCodec {

    private static final JsonMapper MAPPER =
            Json.mapper()
                    .rebuild()
                    .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                    .build();

    private TrackContextCodec() {}

    public static byte[] serialize(TrackContext context) {
        if (context == null) {
            return null;
        }
        return MAPPER.writeValueAsBytes(context);
    }

    public static TrackContext deserialize(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        try {
            return MAPPER.readValue(bytes, TrackContext.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("cannot read TrackContext", e);
        }
    }
}
