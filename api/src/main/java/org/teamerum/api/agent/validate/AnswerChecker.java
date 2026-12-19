package org.teamerum.api.agent.validate;

import java.util.List;
import org.teamerum.api.agent.tool.ToolCallRecord;

public interface AnswerChecker {

    Result check(String text, List<ToolCallRecord> calls);

    record Result(AgentAnswer answer, List<Violation> violations) {

        public boolean accepted() {
            return violations.isEmpty();
        }
    }
}
