package org.teamerum.api.port;

import java.util.List;
import java.util.Optional;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

public interface AircraftReader {

    Optional<AircraftState> find(String icao24);

    List<AircraftState> findIn(Bbox bbox);
}
