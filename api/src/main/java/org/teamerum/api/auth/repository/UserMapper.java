package org.teamerum.api.auth.repository;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserMapper {

    int insert(
            @Param("email") String email,
            @Param("passwordHash") String passwordHash,
            @Param("displayName") String displayName,
            @Param("role") String role,
            @Param("createdMs") long createdMs);

    UserRow findByEmail(@Param("email") String email);

    UserRow findById(@Param("id") long id);

    int updateDisplayName(@Param("id") long id, @Param("displayName") String displayName);

    int deleteById(@Param("id") long id);
}
