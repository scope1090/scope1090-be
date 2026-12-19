package org.teamerum.processor.config;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.teamerum.common.geo.AirportIndex;

public final class AirportIndexLoader {

    private static final Logger log = LoggerFactory.getLogger(AirportIndexLoader.class);

    private static final String EMPTY_CSV =
            "ident,type,name,latitude_deg,longitude_deg,scheduled_service\n";

    private AirportIndexLoader() {}

    public static AirportIndex load(String path) {
        try (Reader reader = Files.newBufferedReader(Path.of(path), StandardCharsets.UTF_8)) {
            AirportIndex index = AirportIndex.fromCsv(reader);
            log.info("airports loaded: count={} path={}", index.size(), path);
            return index;
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            log.warn(
                    "airports csv not usable, airport matching is disabled: path={} cause={}",
                    path,
                    e.toString());
            return AirportIndex.fromCsv(new StringReader(EMPTY_CSV));
        }
    }
}
