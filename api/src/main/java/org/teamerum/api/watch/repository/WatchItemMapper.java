package org.teamerum.api.watch.repository;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WatchItemMapper {

    int insert(
            @Param("userId") long userId,
            @Param("icao24") String icao24,
            @Param("memo") String memo,
            @Param("nowMs") long nowMs);

    long findId(@Param("userId") long userId, @Param("icao24") String icao24);

    WatchItemRow findById(@Param("id") long id);

    List<WatchItemRow> findPage(
            @Param("userId") Long userId, @Param("limit") int limit, @Param("offset") int offset);

    int countByUser(@Param("userId") long userId);

    int updateMemo(@Param("id") long id, @Param("memo") String memo, @Param("nowMs") long nowMs);

    int deleteById(@Param("id") long id);
}
