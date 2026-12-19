package org.teamerum.api.agent.validate;

import java.util.Map;
import org.teamerum.api.agent.prompt.ToolResultFormatter;
import org.teamerum.api.agent.tool.ToolCallRecord;

final class ResultData {

    private ResultData() {}

    @SuppressWarnings("unchecked")
    static Object of(ToolCallRecord call) {
        Object tree = ToolResultFormatter.tree(call.result());
        return tree instanceof Map<?, ?> map ? ((Map<String, Object>) map).get("data") : null;
    }
}
