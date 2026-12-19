package org.teamerum.api.adapter.out.mysql;

import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.teamerum.api.port.TrackReader;
import org.teamerum.api.port.TrackStoreUnavailableException;
import org.teamerum.api.track.TrackPoint;

@Component
public class MysqlTrackReader implements TrackReader {

    private final TrackPointMapper mapper;

    public MysqlTrackReader(TrackPointMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<TrackPoint> find(String icao24, long fromMs, long toMs) {
        try {
            return mapper.findBetween(icao24, fromMs, toMs);
        } catch (DataAccessException e) {
            throw new TrackStoreUnavailableException(e);
        }
    }
}
