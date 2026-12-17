package com.technoboost.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/** Thin wrapper around the application's Jackson mapper for JSON stored in TEXT columns. */
@Component
@RequiredArgsConstructor
public class Json {

    private final ObjectMapper objectMapper;

    public String write(Object value) {
        if (value == null) return null;
        return objectMapper.writeValueAsString(value);
    }

    public Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
    }

    public Object read(String json) {
        if (json == null || json.isBlank()) return null;
        return objectMapper.readValue(json, Object.class);
    }
}
