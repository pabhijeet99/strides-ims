package com.technoboost.system;

import com.technoboost.common.CurrentUser;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Key/value application settings stored in sys_setting (cached in memory). */
@Service
@RequiredArgsConstructor
public class SettingService {

    public static final String CLIENT_CORPORATION = "client.corporation.name";
    public static final String GROWTH_BAND = "analytics.growth.band.pct";
    public static final String ANOMALY_Z = "analytics.anomaly.zscore";
    public static final String ANOMALY_MIN_SALES = "analytics.anomaly.min.sales";
    public static final String MOM_SWING = "analytics.mom.swing.pct";
    public static final String AI_EXTERNAL_SHARING = "ai.external.data.sharing";
    public static final String AI_AUTO_INSIGHTS = "ai.insights.auto.generate";

    private final JdbcTemplate jdbc;
    private final HistoryService historyService;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public record Setting(String key, String value, String category, String valueType,
                          String description, String updatedBy, LocalDateTime updatedAt) {
    }

    public List<Setting> all() {
        return jdbc.query("SELECT * FROM sys_setting ORDER BY category, setting_key", (rs, i) -> new Setting(
                rs.getString("setting_key"), rs.getString("setting_value"), rs.getString("category"),
                rs.getString("value_type"), rs.getString("description"), rs.getString("updated_by"),
                rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime()));
    }

    public String get(String key, String fallback) {
        String v = cache.computeIfAbsent(key, k -> {
            List<String> r = jdbc.queryForList("SELECT setting_value FROM sys_setting WHERE setting_key = ?", String.class, k);
            return r.isEmpty() || r.get(0) == null ? "\u0000" : r.get(0);
        });
        return "\u0000".equals(v) ? fallback : v;
    }

    public double getDouble(String key, double fallback) {
        try {
            return Double.parseDouble(get(key, String.valueOf(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public boolean getBool(String key, boolean fallback) {
        return Boolean.parseBoolean(get(key, String.valueOf(fallback)));
    }

    @Transactional
    public Setting update(String key, String value) {
        Setting existing = all().stream().filter(s -> s.key().equals(key)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Setting", "key", key));
        validate(existing, value);
        jdbc.update("UPDATE sys_setting SET setting_value = ?, updated_by = ?, updated_at = ? WHERE setting_key = ?",
                value, CurrentUser.email(), LocalDateTime.now(), key);
        cache.remove(key);
        historyService.record("SETTING", null, "UPDATE", Map.of("key", key, "value", String.valueOf(existing.value())),
                Map.of("key", key, "value", value), null);
        return all().stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow();
    }

    private void validate(Setting s, String value) {
        if (value == null) throw new BadRequestException("Value is required");
        switch (s.valueType()) {
            case "NUMBER" -> {
                try {
                    if (Double.parseDouble(value) < 0) throw new BadRequestException("Value must be zero or positive");
                } catch (NumberFormatException e) {
                    throw new BadRequestException("Value must be a number");
                }
            }
            case "BOOLEAN" -> {
                if (!value.equals("true") && !value.equals("false")) throw new BadRequestException("Value must be true or false");
            }
            default -> {
                if (value.isBlank() || value.length() > 1000) throw new BadRequestException("Value must be 1-1000 characters");
            }
        }
    }
}
