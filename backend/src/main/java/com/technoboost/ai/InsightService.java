package com.technoboost.ai;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.Json;
import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.enums.Role;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.imports.ImportService.BatchPublishedEvent;
import com.technoboost.market.AnalyticsService;
import com.technoboost.market.AnalyticsService.FamilyRow;
import com.technoboost.market.AnalyticsService.Kpis;
import com.technoboost.market.BatchContext;
import com.technoboost.market.IntelligenceService;
import com.technoboost.market.MarketFilter;
import com.technoboost.system.DataScopeService;
import com.technoboost.system.HistoryService;
import com.technoboost.system.NotificationService;
import com.technoboost.system.SettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Generates reviewable insights for each published dataset. Insights are
 * suggestions only: they start as PENDING_REVIEW and an analyst or approver
 * accepts or dismisses them. Nothing here changes business records.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InsightService {

    private final NamedParameterJdbcTemplate jdbc;
    private final AnalyticsService analytics;
    private final IntelligenceService intelligence;
    private final BatchContext batchContext;
    private final SettingService settings;
    private final AiGateway gateway;
    private final NotificationService notifications;
    private final HistoryService history;
    private final DataScopeService scope;
    private final Json json;

    private record Draft(String category, String severity, String title, String detail, Object evidence,
                         String entityType, Long entityId) {
    }

    @Async("aiExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPublished(BatchPublishedEvent event) {
        if (!settings.getBool(SettingService.AI_AUTO_INSIGHTS, true)) return;
        try {
            int n = generate(event.batchId(), "system");
            notifications.notifyRole(Role.ROLE_ANALYST, n + " new insights to review",
                    "Generated for the newly published dataset", "INFO", "/insights");
        } catch (Exception e) {
            log.error("Insight generation failed for batch {}", event.batchId(), e);
        }
    }

    /** Covers datasets published before insights existed (or while generation was switched off). */
    @Async("aiExecutor")
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void onStartup() {
        Long b = batchContext.currentOrNull();
        if (b == null || !settings.getBool(SettingService.AI_AUTO_INSIGHTS, true)) return;
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM ai_insight WHERE batch_id = :b", Map.of("b", b), Long.class);
        if (n != null && n == 0) {
            try {
                generate(b, "system");
            } catch (Exception e) {
                log.error("Startup insight generation failed", e);
            }
        }
    }

    /** Regenerates the rule-based insights for a batch (replaces earlier PENDING_REVIEW ones). */
    public int generate(long batchId, String actor) {
        MarketFilter f = MarketFilter.none();
        List<Draft> drafts = new ArrayList<>();
        Kpis k = analytics.kpis(f);
        drafts.add(new Draft("SUMMARY", "INFO",
                String.format(Locale.US, "%s: market %s (%s), %s share %s (%s)", k.periodLabel(),
                        AssistantService.money(k.marketSales()), AssistantService.pct(k.marketGrowthPct()), k.clientName(),
                        AssistantService.pct1(k.clientSharePct()), AssistantService.pp(k.shareChangePp())),
                String.format(Locale.US, "%s ranks #%s of %d corporations and leads %d of the %d families where it is present. "
                                + "Client sales %s (%s) vs market %s.", k.clientName(), k.clientRank(), k.corporations(),
                        k.familiesLed(), k.familiesPresent(), AssistantService.money(k.clientSales()),
                        AssistantService.pct(k.clientGrowthPct()), AssistantService.pct(k.marketGrowthPct())),
                k, null, null));

        Map<String, Object> cal = intelligence.calendarPattern(f);
        if (Boolean.TRUE.equals(cal.get("detected"))) {
            drafts.add(new Draft("OBSERVATION", "INFO", "Monthly data follows a 4-4-5 week calendar",
                    "Quarter-end months (Jun, Sep, Dec, Mar) run about " + cal.get("ratio")
                            + "x other months because they contain five weeks. Compare months on a per-week basis.",
                    cal, null, null));
        }

        for (IntelligenceService.Risk r : intelligence.risks(f)) {
            if (!"HIGH".equals(r.severity()) && !"MEDIUM".equals(r.severity())) continue;
            drafts.add(new Draft("RISK", r.severity(), r.title(), r.detail(), r, r.familyId() == null ? null : "FAMILY", r.familyId()));
            if (drafts.size() > 25) break;
        }

        List<FamilyRow> fam = new ArrayList<>(analytics.portfolio(f));
        fam.sort(Comparator.comparing(FamilyRow::opportunityScore).reversed());
        for (FamilyRow r : fam.subList(0, Math.min(5, fam.size()))) {
            drafts.add(new Draft("ACTION", "MEDIUM", "Opportunity: " + r.name(),
                    String.format(Locale.US, "Score %.0f. Market %s (%s), client share %s (%s), position %s, leader %s. "
                                    + "Suggested next step: review portfolio and supply plan for this family.",
                            r.opportunityScore(), AssistantService.money(r.marketSales()), AssistantService.pct(r.marketGrowthPct()),
                            AssistantService.pct1(r.sharePct()), AssistantService.pp(r.shareChangePp()), r.position(), r.leader()),
                    r, "FAMILY", r.id()));
        }
        fam.stream().filter(r -> r.marketGrowthPct() != null && r.marketSales() > 10_000_000)
                .max(Comparator.comparing(FamilyRow::marketGrowthPct))
                .ifPresent(r -> drafts.add(new Draft("TREND", "INFO", "Fastest-growing sizeable family: " + r.name(),
                        "Market " + AssistantService.money(r.marketSales()) + " growing " + AssistantService.pct(r.marketGrowthPct())
                                + "; client share " + AssistantService.pct1(r.sharePct()) + ".", r, "FAMILY", r.id())));

        for (IntelligenceService.Anomaly a : intelligence.anomalies(f, 5)) {
            drafts.add(new Draft("OBSERVATION", "HIGH".equals(a.severity()) ? "MEDIUM" : "LOW",
                    "Unusual " + a.direction().toLowerCase() + " in " + a.family() + " (" + a.month() + ")",
                    String.format(Locale.US, "%s series: %s vs expected %s (z=%.1f). Check for supply, pricing or data issues.",
                            a.series(), AssistantService.money(a.value()), AssistantService.money(a.expected()), a.zScore()),
                    a, a.familyId() == null ? null : "FAMILY", a.familyId()));
        }
        drafts.add(new Draft("NEXT_STEP", "INFO", "Review data quality warnings for the new dataset",
                "Open the Data Quality screen to review warnings and rejected rows before sharing reports.", null, null, null));

        jdbc.update("DELETE FROM ai_insight WHERE batch_id = :b AND status = 'PENDING_REVIEW'", Map.of("b", batchId));
        LocalDateTime now = LocalDateTime.now();
        for (Draft d : drafts) {
            jdbc.update("""
                    INSERT INTO ai_insight (batch_id, category, title, detail, severity, evidence, entity_type, entity_id,
                      generated_by, mode, status, created_at)
                    VALUES (:b, :c, :t, :d, :s, :e, :et, :eid, 'RULES', 'DEMO', 'PENDING_REVIEW', :now)""",
                    new MapSqlParameterSource().addValue("b", batchId).addValue("c", d.category())
                            .addValue("t", trim(d.title(), 300)).addValue("d", trim(d.detail(), 3000))
                            .addValue("s", d.severity()).addValue("e", d.evidence() == null ? null : json.write(d.evidence()))
                            .addValue("et", d.entityType()).addValue("eid", d.entityId()).addValue("now", now));
        }
        history.recordAs("AI_INSIGHT", batchId, "GENERATE", null, Map.of("count", drafts.size(), "mode", gateway.status().mode()),
                "Rule-based insights for batch " + batchId, actor);
        log.info("Generated {} insights for batch {}", drafts.size(), batchId);
        return drafts.size();
    }

    public int regenerate() {
        return generate(batchContext.current(), CurrentUser.email());
    }

    public PagedResponse<Map<String, Object>> list(String status, String category, PageRequestParams p) {
        Long b = batchContext.currentOrNull();
        MapSqlParameterSource ps = new MapSqlParameterSource("b", b == null ? -1L : b)
                .addValue("st", status).addValue("cat", category).addValue("lim", p.size()).addValue("off", p.offset());
        StringBuilder w = new StringBuilder(" WHERE batch_id = :b");
        if (status != null && !status.isBlank()) w.append(" AND status = :st");
        if (category != null && !category.isBlank()) w.append(" AND category = :cat");
        Set<Long> sc = scope.currentScope();
        if (sc != null) {
            // Market-wide insights mix families outside the user's scope, so restricted users see only their families.
            w.append(" AND entity_type = 'FAMILY' AND entity_id IN (:scope)");
            ps.addValue("scope", sc);
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM ai_insight" + w, ps, Long.class);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, category, title, detail, severity, entity_type AS "entityType", entity_id AS "entityId",
                       generated_by AS "generatedBy", mode, status, reviewed_by AS "reviewedBy", reviewed_at AS "reviewedAt",
                       review_comment AS "reviewComment", created_at AS "createdAt"
                FROM ai_insight""" + w + " " + """
                 ORDER BY CASE status WHEN 'PENDING_REVIEW' THEN 0 WHEN 'ACCEPTED' THEN 1 ELSE 2 END,
                          CASE severity WHEN 'HIGH' THEN 0 WHEN 'MEDIUM' THEN 1 WHEN 'LOW' THEN 2 ELSE 3 END, id
                 LIMIT :lim OFFSET :off""", ps);
        int pages = (int) Math.ceil(total / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), total, pages, p.page() + 1 >= pages);
    }

    public Map<String, Object> review(long id, boolean accept, String comment) {
        if (!accept && (comment == null || comment.isBlank())) throw new BadRequestException("Give a reason for dismissing the insight");
        Map<String, Object> before;
        try {
            before = jdbc.queryForMap("SELECT id, status, title FROM ai_insight WHERE id = :id", Map.of("id", id));
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw new ResourceNotFoundException("Insight " + id + " not found");
        }
        String status = accept ? "ACCEPTED" : "DISMISSED";
        jdbc.update("UPDATE ai_insight SET status = :s, reviewed_by = :u, reviewed_at = :now, review_comment = :c WHERE id = :id",
                new MapSqlParameterSource("s", status).addValue("u", CurrentUser.email()).addValue("now", LocalDateTime.now())
                        .addValue("c", comment).addValue("id", id));
        history.record("AI_INSIGHT", id, "REVIEW", before, Map.of("status", status), comment);
        return Map.of("id", id, "status", status);
    }

    private static String trim(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
