package org.teamerum.sink.adapter.out.mysql;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PartitionMapper {

    record NewPartition(String name, long lessThanMs, String day) {}

    List<String> partitionNames();

    void addPartitions(@Param("partitions") List<NewPartition> partitions);

    void dropPartition(@Param("name") String name);
}
