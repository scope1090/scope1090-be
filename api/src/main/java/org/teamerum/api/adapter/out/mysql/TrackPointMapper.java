package org.teamerum.api.adapter.out.mysql;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.teamerum.api.track.TrackPoint;

@Mapper
public interface TrackPointMapper {

    List<TrackPoint> findBetween(
            @Param("icao24") String icao24, @Param("fromMs") long fromMs, @Param("toMs") long toMs);
}
