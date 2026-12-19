package org.teamerum.api.adapter.out.mysql;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.teamerum.api.event.EventQuery;

@Mapper
public interface FlightEventMapper {

    List<FlightEventRow> find(@Param("q") EventQuery query);
}
