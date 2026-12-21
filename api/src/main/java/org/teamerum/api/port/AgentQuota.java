package org.teamerum.api.port;

import java.time.LocalDate;

public interface AgentQuota {

    boolean tryConsume(long userId, LocalDate day, int limit);

    void release(long userId, LocalDate day);
}
