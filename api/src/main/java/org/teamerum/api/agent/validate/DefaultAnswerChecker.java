package org.teamerum.api.agent.validate;

import java.util.ArrayList;
import java.util.List;
import org.teamerum.api.agent.tool.ToolCallRecord;

public class DefaultAnswerChecker implements AnswerChecker {

    @Override
    public Result check(String text, List<ToolCallRecord> calls) {
        AgentAnswer answer;
        try {
            answer = AgentAnswerParser.parse(text);
        } catch (AnswerFormatException e) {
            return new Result(
                    null, List.of(new Violation(Violation.Code.FORMAT_ERROR, e.getMessage())));
        }
        List<Violation> violations = new ArrayList<>();
        violations.addAll(ClaimValidator.validate(answer, calls));
        violations.addAll(AnswerTextValidator.validate(answer, calls));
        return new Result(answer, List.copyOf(violations));
    }
}
