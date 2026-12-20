package org.teamerum.api.agent.investigate;

import org.teamerum.api.agent.run.AgentOutcome;
import org.teamerum.api.event.EventAnalysis;

public record InvestigationResult(EventAnalysis analysis, boolean storable, AgentOutcome outcome) {}
