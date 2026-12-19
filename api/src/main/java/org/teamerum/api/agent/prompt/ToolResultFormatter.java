package org.teamerum.api.agent.prompt;

import java.util.List;
import java.util.Map;
import org.teamerum.api.agent.tool.ToolResult;
import org.teamerum.common.Json;

public final class ToolResultFormatter {

    private ToolResultFormatter() {}

    public static Object tree(ToolResult<?> result) {
        Object tree = Json.fromJson(Json.toJson(result), Object.class);
        clean(tree);
        return tree;
    }

    public static String format(ToolResult<?> result) {
        Object tree = tree(result);
        String json = Json.toJson(tree).replace("<", "\\u003c");
        return "<tool_result call_id=\"" + result.callId() + "\">\n" + json + "\n</tool_result>";
    }

    @SuppressWarnings("unchecked")
    private static void clean(Object node) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> object = (Map<String, Object>) map;
            for (Map.Entry<String, Object> entry : object.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String text) {
                    if ("callsign".equals(entry.getKey())) {
                        entry.setValue(ExternalText.callsign(text));
                    } else if ("registration".equals(entry.getKey())) {
                        entry.setValue(ExternalText.registration(text));
                    }
                } else {
                    clean(value);
                }
            }
        } else if (node instanceof List<?> list) {
            for (Object item : list) {
                clean(item);
            }
        }
    }
}
