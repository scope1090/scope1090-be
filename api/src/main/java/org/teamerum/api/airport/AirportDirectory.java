package org.teamerum.api.airport;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.teamerum.common.geo.Airport;
import org.teamerum.common.geo.AirportIndex;

@Component
public class AirportDirectory {

    private static final Logger log = LoggerFactory.getLogger(AirportDirectory.class);

    private final AirportIndex index;

    public AirportDirectory(@Value("${api.static.airports-csv}") String path) {
        this.index = load(path);
    }

    public boolean available() {
        return index != null;
    }

    public Optional<Airport> find(String icao) {
        return index == null ? Optional.empty() : index.byIcao(icao);
    }

    private static AirportIndex load(String path) {
        try (Reader reader = Files.newBufferedReader(Path.of(path), StandardCharsets.UTF_8)) {
            AirportIndex loaded = AirportIndex.fromCsv(reader);
            log.info("airports loaded: count={} path={}", loaded.size(), path);
            return loaded;
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            log.warn(
                    "airports csv not usable, airport traffic is disabled: path={} cause={}",
                    path,
                    e.toString());
            return null;
        }
    }
}
