package org.teamerum.api.adapter.out.mysql;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface EventAnalysisMapper {

    int insert(@Param("a") EventAnalysisRow row);
}
