package org.teamerum.api.agent.tool;

import java.util.Map;

public final class ToolArgs {

    private final Map<String, Object> values;

    public ToolArgs(Map<String, Object> values) {
        this.values = values == null ? Map.of() : values;
    }

    public String string(String name) {
        Object value = values.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        throw new ToolInputException(name + " must be a string");
    }

    public Double number(String name) {
        Object value = values.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        throw new ToolInputException(name + " must be a number");
    }

    public Long longValue(String name) {
        Object value = values.get(name);
        if (value == null) {
            return null;
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short) {
            return ((Number) value).longValue();
        }
        if (value instanceof Number number) {
            double asDouble = number.doubleValue();
            if (asDouble == Math.rint(asDouble)
                    && asDouble >= Long.MIN_VALUE
                    && asDouble <= Long.MAX_VALUE) {
                return (long) asDouble;
            }
        }
        throw new ToolInputException(name + " must be an integer");
    }

    public Integer intValue(String name) {
        Long value = longValue(name);
        if (value == null) {
            return null;
        }
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new ToolInputException(name + " must be an integer");
        }
        return value.intValue();
    }
}
