package org.teamerum.sink.adapter.out.mysql;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface TrackPointMapper {

    void insert(@Param("rows") List<TrackPointRow> rows);
}
