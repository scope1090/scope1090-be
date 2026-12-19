package org.teamerum.api.agent.run;

import java.util.Optional;

public class AgentService {

    private final AgentRunner runner;
    private final SlidingWindowLimiter limiter;
    private final QuestionCache cache;

    public AgentService(AgentRunner runner, SlidingWindowLimiter limiter, QuestionCache cache) {
        this.runner = runner;
        this.limiter = limiter;
        this.cache = cache;
    }

    public AgentReply ask(String question) {
        Optional<AgentOutcome> cached = cache.get(question);
        if (cached.isPresent()) {
            return AgentReply.answered(cached.get(), true);
        }
        if (!limiter.tryAcquire()) {
            return AgentReply.rateLimited();
        }
        AgentOutcome outcome = runner.run(question);
        if (outcome.status() == AgentOutcome.Status.COMPLETED) {
            cache.put(question, outcome);
        }
        return AgentReply.answered(outcome, false);
    }
}
