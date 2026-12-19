package org.teamerum.api.port;

import java.util.List;
import org.teamerum.api.track.TrackPoint;

public interface TrackReader {

    List<TrackPoint> find(String icao24, long fromMs, long toMs);
}
