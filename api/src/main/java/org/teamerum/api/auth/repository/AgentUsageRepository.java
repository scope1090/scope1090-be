package org.teamerum.api.auth.repository;

import java.time.LocalDate;
import org.springframework.stereotype.Repository;
import org.teamerum.api.port.AgentQuota;

@Repository
public class AgentUsageRepository implements AgentQuota {

    private final AgentUsageMapper mapper;

    public AgentUsageRepository(AgentUsageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean tryConsume(long userId, LocalDate day, int limit) {
        mapper.insertIfAbsent(userId, day);
        return mapper.increment(userId, day, limit) == 1;
    }

    @Override
    public void release(long userId, LocalDate day) {
        mapper.decrement(userId, day);
    }
}
