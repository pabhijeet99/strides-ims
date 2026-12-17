package com.technoboost.controller;

import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.system.HistoryService;
import com.technoboost.system.NotificationService;
import com.technoboost.system.SettingService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "System", description = "Notifications, settings, record history and global search")
@RestController
@RequestMapping("/api/v1")
@PreAuthorize(Roles.ANY)
@RequiredArgsConstructor
public class SystemController {

    private final NotificationService notifications;
    private final SettingService settings;
    private final HistoryService history;
    private final NamedParameterJdbcTemplate jdbc;
    private final com.technoboost.system.DataScopeService scope;

    public record SettingUpdate(String value) {
    }

    @GetMapping("/notifications")
    public ApiResponse<Map<String, Object>> notifications(@RequestParam(defaultValue = "30") int limit) {
        return ApiResponse.success("OK", Map.of("items", notifications.mine(Math.min(limit, 100)),
                "unread", notifications.unreadCount()));
    }

    @PostMapping("/notifications/{id}/read")
    public ApiResponse<Void> read(@PathVariable Long id) {
        notifications.markRead(id);
        return ApiResponse.success("OK");
    }

    @PostMapping("/notifications/read-all")
    public ApiResponse<Void> readAll() {
        notifications.markAllRead();
        return ApiResponse.success("OK");
    }

    @PreAuthorize(Roles.ADMIN)
    @GetMapping("/settings")
    public ApiResponse<List<SettingService.Setting>> settings() {
        return ApiResponse.success("OK", settings.all());
    }

    @PreAuthorize(Roles.ADMIN)
    @PutMapping("/settings/{key}")
    public ApiResponse<SettingService.Setting> update(@PathVariable String key, @RequestBody SettingUpdate r) {
        return ApiResponse.success("Setting updated", settings.update(key, r.value()));
    }

    @PreAuthorize(Roles.GOVERNANCE)
    @GetMapping("/history")
    public ApiResponse<PagedResponse<HistoryService.HistoryEntry>> history(@RequestParam(required = false) String entityType,
            @RequestParam(required = false) String user, @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return ApiResponse.success("OK", history.search(entityType, user, q, PageRequestParams.of(page, size, null, "desc")));
    }

    @PreAuthorize(Roles.GOVERNANCE)
    @GetMapping("/history/{entityType}/{entityId}")
    public ApiResponse<List<HistoryService.HistoryEntry>> entityHistory(@PathVariable String entityType, @PathVariable Long entityId) {
        return ApiResponse.success("OK", history.forEntity(entityType, entityId));
    }

    /** Global search across families, corporations, molecules and SKUs (respecting data scope for families). */
    @GetMapping("/search")
    public ApiResponse<List<Map<String, Object>>> search(@RequestParam String q) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (q == null || q.trim().length() < 2) return ApiResponse.success("OK", out);
        String like = "%" + q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        var sc = scope.currentScope();
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("q", like);
        p.put("ids", sc == null || sc.isEmpty() ? List.of(-1L) : sc);
        String famScope = sc == null ? "" : " AND id IN (:ids)";
        add(out, "Product family", "/portfolio/", jdbc.queryForList(
                "SELECT id, name FROM md_product_family WHERE is_deleted = FALSE AND name ILIKE :q" + famScope + " ORDER BY name LIMIT 8", p));
        add(out, "Corporation", "/competitors/", jdbc.queryForList(
                "SELECT id, name FROM md_corporation WHERE is_deleted = FALSE AND name ILIKE :q ORDER BY name LIMIT 6", p));
        add(out, "Molecule", "/master-data/molecules/", jdbc.queryForList(
                "SELECT id, name FROM md_molecule WHERE is_deleted = FALSE AND name ILIKE :q ORDER BY name LIMIT 5", p));
        add(out, "SKU", "/master-data/skus/", jdbc.queryForList(
                "SELECT id, ndc_label || ' · ' || pack_desc AS name FROM md_sku WHERE is_deleted = FALSE AND (ndc_label ILIKE :q OR ndc_code ILIKE :q)"
                        + (sc == null ? "" : " AND product_family_id IN (:ids)") + " ORDER BY ndc_label LIMIT 6", p));
        return ApiResponse.success("OK", out);
    }

    private static void add(List<Map<String, Object>> out, String kind, String route, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("id", r.get("id"));
            m.put("label", r.get("name"));
            m.put("route", route + r.get("id"));
            out.add(m);
        }
    }
}
