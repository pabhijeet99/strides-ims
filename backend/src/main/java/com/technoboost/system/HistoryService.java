package com.technoboost.system;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.Json;
import com.technoboost.common.PageRequestParams;
import com.technoboost.common.SqlWhere;
import com.technoboost.dto.response.PagedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Append-only record history (who changed what, when, before/after).
 * There is deliberately no update or delete path for this table.
 */
@Service
@RequiredArgsConstructor
public class HistoryService {

    private final NamedParameterJdbcTemplate jdbc;
    private final Json json;

    public record HistoryEntry(Long id, String entityType, Long entityId, String action, Object before,
                               Object after, String reason, String changedBy, LocalDateTime changedAt) {
    }

    public void record(String entityType, Long entityId, String action, Object before, Object after, String reason) {
        recordAs(entityType, entityId, action, before, after, reason, CurrentUser.email());
    }

    public void recordAs(String entityType, Long entityId, String action, Object before, Object after,
                         String reason, String actor) {
        jdbc.update("""
                INSERT INTO sys_record_history (entity_type, entity_id, action, before_json, after_json, reason, changed_by, changed_at)
                VALUES (:t, :id, :a, :b, :af, :r, :u, :at)""",
                Map.of("t", entityType, "id", entityId == null ? -1L : entityId, "a", action,
                        "b", before == null ? "" : json.write(before), "af", after == null ? "" : json.write(after),
                        "r", reason == null ? "" : reason, "u", actor == null ? CurrentUser.SYSTEM : actor,
                        "at", LocalDateTime.now()));
    }

    public List<HistoryEntry> forEntity(String entityType, Long entityId) {
        return jdbc.query("SELECT * FROM sys_record_history WHERE entity_type = :t AND entity_id = :id ORDER BY changed_at DESC, id DESC",
                Map.of("t", entityType, "id", entityId), (rs, i) -> map(rs));
    }

    public PagedResponse<HistoryEntry> search(String entityType, String user, String q, PageRequestParams p) {
        SqlWhere w = new SqlWhere()
                .eq("entity_type", "t", entityType)
                .ilike("changed_by", "u", user)
                .ilike("COALESCE(after_json,'') || COALESCE(before_json,'') || COALESCE(reason,'')", "q", q);
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM sys_record_history" + w.sql(), w.params(), Long.class);
        w.param("lim", p.size()).param("off", p.offset());
        List<HistoryEntry> rows = jdbc.query("SELECT * FROM sys_record_history" + w.sql()
                + " ORDER BY changed_at DESC, id DESC LIMIT :lim OFFSET :off", w.params(), (rs, i) -> map(rs));
        int pages = (int) Math.ceil(total / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), total, pages, p.page() + 1 >= pages);
    }

    private HistoryEntry map(java.sql.ResultSet rs) throws java.sql.SQLException {
        long eid = rs.getLong("entity_id");
        return new HistoryEntry(rs.getLong("id"), rs.getString("entity_type"), eid < 0 ? null : eid,
                rs.getString("action"), json.read(emptyToNull(rs.getString("before_json"))),
                json.read(emptyToNull(rs.getString("after_json"))), emptyToNull(rs.getString("reason")),
                rs.getString("changed_by"), rs.getTimestamp("changed_at").toLocalDateTime());
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }
}
