package com.technoboost.workflow;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.Json;
import com.technoboost.common.PageRequestParams;
import com.technoboost.common.SqlWhere;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.enums.Role;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ForbiddenException;
import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.system.HistoryService;
import com.technoboost.system.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Creates and queries maker-checker approval requests (no decision logic here). */
@Service
@RequiredArgsConstructor
public class ApprovalRequestService {

    public static final String IMPORT_PUBLISH = "IMPORT_PUBLISH";
    public static final String MASTER_CREATE = "MASTER_CREATE";
    public static final String MASTER_UPDATE = "MASTER_UPDATE";
    public static final String MASTER_DELETE = "MASTER_DELETE";
    public static final String MASTER_BULK = "MASTER_BULK";

    private final NamedParameterJdbcTemplate jdbc;
    private final Json json;
    private final NotificationService notifications;
    private final HistoryService history;

    public record ApprovalRequest(Long id, String requestType, String entityType, Long entityId, String title,
                                  Object payload, Object previousPayload, String justification, String status,
                                  Long requestedById, String requestedByName, LocalDateTime requestedAt,
                                  Long decidedById, String decidedByName, LocalDateTime decidedAt,
                                  String decisionComment, String signatureMeaning, Long version) {
    }

    @Transactional
    public long create(String type, String entityType, Long entityId, String title, Object payload,
                       Object previousPayload, String justification) {
        Long uid = CurrentUser.id();
        if (uid == null) throw new ForbiddenException("Authentication required");
        Integer open = jdbc.queryForObject("""
                SELECT COUNT(*) FROM wf_approval_request WHERE status = 'PENDING' AND entity_type = :t
                  AND entity_id = :id AND request_type = :rt""",
                Map.of("t", entityType, "id", entityId == null ? -1L : entityId, "rt", type), Integer.class);
        if (entityId != null && open != null && open > 0) {
            throw new BadRequestException("There is already a pending request for this record");
        }
        LocalDateTime now = LocalDateTime.now();
        Long id = jdbc.queryForObject("""
                INSERT INTO wf_approval_request (request_type, entity_type, entity_id, title, payload, previous_payload,
                  justification, status, requested_by_id, requested_by_name, requested_at, created_by, created_date, version)
                VALUES (:rt, :t, :eid, :title, :p, :pp, :j, 'PENDING', :uid, :uname, :now, :email, :now, 0) RETURNING id""",
                new MapSqlParameterSource()
                        .addValue("rt", type).addValue("t", entityType).addValue("eid", entityId).addValue("title", title)
                        .addValue("p", json.write(payload)).addValue("pp", json.write(previousPayload))
                        .addValue("j", justification).addValue("uid", uid).addValue("uname", CurrentUser.displayName())
                        .addValue("now", now).addValue("email", CurrentUser.email()), Long.class);
        history.record("APPROVAL_REQUEST", id, "SUBMIT", null, Map.of("type", type, "title", title), justification);
        notifications.notifyRole(Role.ROLE_APPROVER, "Approval needed: " + title,
                "Submitted by " + CurrentUser.displayName(), "WARNING", "/approvals?id=" + id);
        return id;
    }

    public ApprovalRequest get(long id) {
        List<ApprovalRequest> r = jdbc.query("SELECT * FROM wf_approval_request WHERE id = :id AND is_deleted = FALSE",
                Map.of("id", id), (rs, i) -> map(rs));
        if (r.isEmpty()) throw new ResourceNotFoundException("Approval request", "id", id);
        return r.get(0);
    }

    public PagedResponse<ApprovalRequest> search(String status, String type, boolean mine, String q, PageRequestParams p) {
        SqlWhere w = new SqlWhere().add("is_deleted = FALSE")
                .eq("status", "st", status)
                .eq("request_type", "rt", type)
                .ilike("title || ' ' || requested_by_name", "q", q);
        if (mine) w.eq("requested_by_id", "uid", CurrentUser.id());
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM wf_approval_request" + w.sql(), w.params(), Long.class);
        w.param("lim", p.size()).param("off", p.offset());
        List<ApprovalRequest> rows = jdbc.query("SELECT * FROM wf_approval_request" + w.sql()
                        + " ORDER BY CASE status WHEN 'PENDING' THEN 0 ELSE 1 END, requested_at DESC LIMIT :lim OFFSET :off",
                w.params(), (rs, i) -> map(rs));
        long t = total == null ? 0 : total;
        int pages = (int) Math.ceil(t / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), t, pages, p.page() + 1 >= pages);
    }

    public long pendingCount() {
        Long c = jdbc.queryForObject("SELECT COUNT(*) FROM wf_approval_request WHERE status = 'PENDING' AND is_deleted = FALSE",
                Map.of(), Long.class);
        return c == null ? 0 : c;
    }

    @Transactional
    public void cancel(long id) {
        ApprovalRequest r = get(id);
        if (!"PENDING".equals(r.status())) throw new BadRequestException("Only pending requests can be cancelled");
        if (!r.requestedById().equals(CurrentUser.id()) && !CurrentUser.isAdmin()) {
            throw new ForbiddenException("Only the requester can cancel this request");
        }
        jdbc.update("UPDATE wf_approval_request SET status = 'CANCELLED', last_modified_date = :now, updated_by = :u, version = version + 1 WHERE id = :id",
                Map.of("now", LocalDateTime.now(), "u", CurrentUser.email(), "id", id));
        history.record("APPROVAL_REQUEST", id, "CANCEL", null, null, null);
    }

    ApprovalRequest map(ResultSet rs) throws SQLException {
        long decidedBy = rs.getLong("decided_by_id");
        boolean decidedNull = rs.wasNull();
        long eid = rs.getLong("entity_id");
        boolean eidNull = rs.wasNull();
        return new ApprovalRequest(rs.getLong("id"), rs.getString("request_type"), rs.getString("entity_type"),
                eidNull ? null : eid, rs.getString("title"), json.read(rs.getString("payload")),
                json.read(rs.getString("previous_payload")), rs.getString("justification"), rs.getString("status"),
                rs.getLong("requested_by_id"), rs.getString("requested_by_name"),
                rs.getTimestamp("requested_at").toLocalDateTime(), decidedNull ? null : decidedBy,
                rs.getString("decided_by_name"),
                rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toLocalDateTime(),
                rs.getString("decision_comment"), rs.getString("signature_meaning"), rs.getLong("version"));
    }
}
