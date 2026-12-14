package org.teamerum.sink.adapter.out.mysql;

import java.util.List;
import org.springframework.stereotype.Component;
import org.teamerum.common.model.AircraftState;
import org.teamerum.sink.port.TrackPointWriter;

@Component
public class MysqlTrackPointWriter implements TrackPointWriter {

    private final TrackPointMapper mapper;

    public MysqlTrackPointWriter(TrackPointMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void write(List<AircraftState> states) {
        if (states.isEmpty()) {
            return;
        }
        mapper.insert(states.stream().map(TrackPointRow::from).toList());
    }
}
