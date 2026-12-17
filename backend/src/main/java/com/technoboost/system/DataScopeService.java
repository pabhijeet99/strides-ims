package com.technoboost.system;

import com.technoboost.common.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Row-level data scope: a user with rows in usr_data_scope sees only those
 * product families everywhere (dashboards, grids, exports and the AI assistant).
 * No rows = unrestricted. Administrators are always unrestricted.
 */
@Service
@RequiredArgsConstructor
public class DataScopeService {

    private final JdbcTemplate jdbc;
    private final HistoryService historyService;

    /** @return allowed family ids, or null when the user is unrestricted. */
    public Set<Long> currentScope() {
        Long uid = CurrentUser.id();
        if (uid == null || CurrentUser.isAdmin()) return null;
        return scopeOf(uid);
    }

    public Set<Long> scopeOf(Long userId) {
        List<Long> ids = jdbc.queryForList("SELECT product_family_id FROM usr_data_scope WHERE user_id = ?", Long.class, userId);
        return ids.isEmpty() ? null : new HashSet<>(ids);
    }

    @Transactional
    public void setScope(Long userId, Set<Long> familyIds) {
        Set<Long> before = scopeOf(userId);
        jdbc.update("DELETE FROM usr_data_scope WHERE user_id = ?", userId);
        if (familyIds != null) {
            for (Long fid : familyIds) {
                jdbc.update("INSERT INTO usr_data_scope (user_id, product_family_id, granted_by, granted_at) VALUES (?,?,?,?)",
                        userId, fid, CurrentUser.email(), LocalDateTime.now());
            }
        }
        historyService.record("USER_DATA_SCOPE", userId, "UPDATE",
                Map.of("familyIds", before == null ? "ALL" : before),
                Map.of("familyIds", familyIds == null || familyIds.isEmpty() ? "ALL" : familyIds), null);
    }
}
