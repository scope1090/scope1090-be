package org.teamerum.api.adapter.out.mysql;

import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;

@Component
public class MysqlEventReader implements EventReader {

    private final FlightEventMapper mapper;

    public MysqlEventReader(FlightEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<EventView> find(EventQuery query) {
        try {
            return mapper.find(query).stream().map(FlightEventRow::toView).toList();
        } catch (DataAccessException e) {
            throw new EventStoreUnavailableException(e);
        }
    }
}
