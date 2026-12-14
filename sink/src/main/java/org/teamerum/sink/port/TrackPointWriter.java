package org.teamerum.sink.port;

import java.util.List;
import org.teamerum.common.model.AircraftState;

public interface TrackPointWriter {

    /** 같은 icao24, ts_event_ms는 한 번만 저장 */
    void write(List<AircraftState> states);
}
