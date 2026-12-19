package org.teamerum.api.agent.run;

public record AgentReply(Status status, boolean cached, AgentOutcome outcome) {

    public enum Status {
        ANSWERED,
        RATE_LIMITED
    }

    public static AgentReply answered(AgentOutcome outcome, boolean cached) {
        return new AgentReply(Status.ANSWERED, cached, outcome);
    }

    public static AgentReply rateLimited() {
        return new AgentReply(Status.RATE_LIMITED, false, null);
    }
}
