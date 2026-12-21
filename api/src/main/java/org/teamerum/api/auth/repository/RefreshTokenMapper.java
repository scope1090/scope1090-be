package org.teamerum.api.auth.repository;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefreshTokenMapper {

    int insert(
            @Param("userId") long userId,
            @Param("tokenHash") String tokenHash,
            @Param("familyId") String familyId,
            @Param("createdMs") long createdMs,
            @Param("expiresMs") long expiresMs);

    RefreshTokenRow findByHash(@Param("tokenHash") String tokenHash);

    RefreshTokenRow findByHashForUpdate(@Param("tokenHash") String tokenHash);

    int markUsed(@Param("tokenHash") String tokenHash, @Param("nowMs") long nowMs);

    int revokeFamily(@Param("familyId") String familyId, @Param("nowMs") long nowMs);
}
