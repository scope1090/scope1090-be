package org.teamerum.api.port;

import java.util.List;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;

public interface EventReader {

    /** ts_event_ms 최신순 */
    List<EventView> find(EventQuery query);
}
