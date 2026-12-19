package org.teamerum.sink.adapter.out.mysql;

import java.util.List;
import org.springframework.stereotype.Component;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.sink.port.EventWriter;

@Component
public class MysqlEventWriter implements EventWriter {

    private final FlightEventMapper mapper;

    public MysqlEventWriter(FlightEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void write(List<AircraftEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        mapper.insert(events.stream().map(FlightEventRow::from).toList());
    }
}
