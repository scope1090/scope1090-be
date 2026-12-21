package org.teamerum.api.auth.repository;

import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AgentUsageMapper {

    int insertIfAbsent(@Param("userId") long userId, @Param("day") LocalDate day);

    int increment(
            @Param("userId") long userId, @Param("day") LocalDate day, @Param("limit") int limit);

    int decrement(@Param("userId") long userId, @Param("day") LocalDate day);
}
