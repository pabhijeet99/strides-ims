package com.technoboost.system;

import com.technoboost.common.CurrentUser;
import com.technoboost.enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** In-app notifications addressed to a user or to everyone holding a role. */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NamedParameterJdbcTemplate jdbc;

    public record Notification(Long id, String title, String message, String severity, String link,
                               LocalDateTime createdAt, boolean read) {
    }

    public void notifyUser(Long userId, String title, String message, String severity, String link) {
        if (userId == null) return;
        insert(userId, null, title, message, severity, link);
    }

    public void notifyRole(Role role, String title, String message, String severity, String link) {
        insert(null, role.name(), title, message, severity, link);
    }

    private void insert(Long userId, String role, String title, String message, String severity, String link) {
        jdbc.update("""
                INSERT INTO sys_notification (user_id, target_role, title, message, severity, link, created_at)
                VALUES (:u, :r, :t, :m, :s, :l, :c)""",
                new MapSqlParameterSource().addValue("u", userId).addValue("r", role).addValue("t", title)
                        .addValue("m", message).addValue("s", severity == null ? "INFO" : severity)
                        .addValue("l", link).addValue("c", LocalDateTime.now()));
    }

    private static final String VISIBLE = """
            FROM sys_notification n
            LEFT JOIN sys_notification_read nr ON nr.notification_id = n.id AND nr.user_id = :uid
            WHERE (n.user_id = :uid OR n.target_role = :role OR (n.target_role = 'ROLE_APPROVER' AND :role = 'ROLE_ADMIN'))
            """;

    public List<Notification> mine(int limit) {
        return jdbc.query("SELECT n.*, nr.read_at " + VISIBLE + " ORDER BY n.created_at DESC LIMIT :lim",
                params().addValue("lim", limit),
                (rs, i) -> new Notification(rs.getLong("id"), rs.getString("title"), rs.getString("message"),
                        rs.getString("severity"), rs.getString("link"),
                        rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("read_at") != null));
    }

    public long unreadCount() {
        return jdbc.queryForObject("SELECT COUNT(*) " + VISIBLE + " AND nr.read_at IS NULL", params(), Long.class);
    }

    public void markRead(Long id) {
        jdbc.update("""
                INSERT INTO sys_notification_read (notification_id, user_id, read_at) VALUES (:id, :uid, :at)
                ON CONFLICT DO NOTHING""", params().addValue("id", id).addValue("at", LocalDateTime.now()));
    }

    public void markAllRead() {
        jdbc.update("INSERT INTO sys_notification_read (notification_id, user_id, read_at) SELECT n.id, :uid, :at "
                + VISIBLE + " AND nr.read_at IS NULL ON CONFLICT DO NOTHING", params().addValue("at", LocalDateTime.now()));
    }

    private MapSqlParameterSource params() {
        String role = CurrentUser.principal()
                .flatMap(p -> p.getAuthorities().stream().findFirst().map(a -> a.getAuthority()))
                .orElse("NONE");
        return new MapSqlParameterSource(Map.of("uid", CurrentUser.id() == null ? -1L : CurrentUser.id(), "role", role));
    }
}
