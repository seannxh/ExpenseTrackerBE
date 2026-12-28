package com.springboot.api.expensetracker.agent.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small builders for OpenAI function-calling JSON schemas, so tool definitions stay readable. */
final class ToolSchema {

    private ToolSchema() {
    }

    static Map<String, Object> function(String name, String description,
                                        Map<String, Object> properties, List<String> required) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        parameters.put("required", required);
        parameters.put("additionalProperties", false);

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    static Map<String, Object> property(String type, String description) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", type);
        p.put("description", description);
        return p;
    }

    static Map<String, Object> dateRangeProperties() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("start_date", property("string", "Inclusive start date, YYYY-MM-DD. Omit for no lower bound."));
        props.put("end_date", property("string", "Inclusive end date, YYYY-MM-DD. Omit for no upper bound."));
        return props;
    }
}
