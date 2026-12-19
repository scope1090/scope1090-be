package org.teamerum.sink.port;

import java.util.List;
import org.teamerum.common.model.AircraftEvent;

public interface EventWriter {

    /** 같은 event_id는 한 번만 저장 */
    void write(List<AircraftEvent> events);
}
