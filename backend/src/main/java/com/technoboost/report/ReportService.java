package com.technoboost.report;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.Json;
import com.technoboost.common.PageRequestParams;
import com.technoboost.common.XlsxWriter;
import com.technoboost.common.XlsxWriter.Col;
import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.imports.ImportService;
import com.technoboost.market.AnalyticsService;
import com.technoboost.market.BatchContext;
import com.technoboost.market.ExplorerService;
import com.technoboost.market.IntelligenceService;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketFilter;
import com.technoboost.system.HistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Standard reports. Each report is defined once and rendered either as a JSON
 * preview for the screen or as an .xlsx download, from the same rows, so the
 * screen and the file always agree. All reports respect the user's data scope.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private final AnalyticsService analytics;
    private final IntelligenceService intelligence;
    private final ExplorerService explorer;
    private final ImportService imports;
    private final HistoryService history;
    private final BatchContext batch;
    private final NamedParameterJdbcTemplate jdbc;
    private final Json json;

    public record ReportDef(String id, String title, String description, String category, boolean usesFilters,
                            List<String> roles) {
    }

    public record ReportData(String id, String title, String subtitle, List<Col> columns,
                             List<Map<String, Object>> rows, int totalRows) {
    }

    private static final List<String> ALL = List.of("ROLE_USER", "ROLE_EXECUTIVE", "ROLE_ANALYST", "ROLE_DATA_STEWARD",
            "ROLE_APPROVER", "ROLE_ADMIN");
    private static final List<String> GOVERNANCE = List.of("ROLE_DATA_STEWARD", "ROLE_APPROVER", "ROLE_ADMIN");

    private static final List<ReportDef> DEFS = List.of(
            new ReportDef("executive-summary", "Executive summary", "Headline KPIs and MAT trend for market and client",
                    "Performance", true, ALL),
            new ReportDef("portfolio", "Product family portfolio", "Market size, growth, client share, position and opportunity score by family",
                    "Performance", true, ALL),
            new ReportDef("competitors", "Competitor landscape", "Corporations ranked by MAT sales with share change and overlap with the client",
                    "Market", true, ALL),
            new ReportDef("channels", "Channel performance", "Sales, growth and client share by channel and super channel",
                    "Market", true, ALL),
            new ReportDef("monthly-trend", "Monthly sales trend", "Twelve months of market and client sales and units",
                    "Performance", true, ALL),
            new ReportDef("risks", "Risk register", "Share loss, decline, price erosion, exits and new entrants",
                    "Intelligence", true, ALL),
            new ReportDef("records", "Record extract", "Row-level IQVIA records with all MAT years (up to 50,000 rows)",
                    "Data", true, List.of("ROLE_ANALYST", "ROLE_DATA_STEWARD", "ROLE_ADMIN")),
            new ReportDef("data-quality", "Data quality issues", "Validation issues of the published import with rule and source row",
                    "Governance", false, GOVERNANCE),
            new ReportDef("audit-history", "Record change history", "Append-only history of changes, approvals and signatures",
                    "Governance", false, GOVERNANCE));

    public List<ReportDef> catalogue() {
        return DEFS.stream().filter(d -> d.roles().stream().anyMatch(CurrentUser::hasRole) || CurrentUser.isAdmin()).toList();
    }

    private ReportDef def(String id) {
        ReportDef d = catalogue().stream().filter(x -> x.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Report " + id + " is not available"));
        return d;
    }

    public ReportData build(String id, MarketFilter f, int maxRows) {
        ReportDef d = def(id);
        int year = analytics.year(f);
        String sub = "MAT " + year + " · " + scopeLabel(f);
        List<Col> cols = new ArrayList<>();
        List<Map<String, Object>> rows;
        switch (id) {
            case "executive-summary" -> {
                var k = analytics.kpis(f);
                cols = List.of(Col.text("metric", "Metric"), Col.text("value", "Value"), Col.text("previous", "Prior year"),
                        Col.text("change", "Change"));
                rows = new ArrayList<>();
                rows.add(row("metric", "Market sales (USD)", "value", k.marketSales(), "previous", k.marketSalesPrev(), "change", k.marketGrowthPct()));
                rows.add(row("metric", k.clientName() + " sales (USD)", "value", k.clientSales(), "previous", k.clientSalesPrev(), "change", k.clientGrowthPct()));
                rows.add(row("metric", k.clientName() + " value share %", "value", k.clientSharePct(), "previous", k.clientSharePrevPct(), "change", k.shareChangePp()));
                rows.add(row("metric", k.clientName() + " rank", "value", k.clientRank(), "previous", null, "change", null));
                rows.add(row("metric", "Market units", "value", k.marketUnits(), "previous", k.marketUnitsPrev(), "change", k.unitGrowthPct()));
                rows.add(row("metric", "Average price per unit (USD)", "value", k.pricePerUnit(), "previous", k.pricePerUnitPrev(), "change", k.priceChangePct()));
                rows.add(row("metric", "Families led / present / tracked", "value", k.familiesLed() + " / " + k.familiesPresent() + " / " + k.familiesTotal(), "previous", null, "change", null));
                for (var t : analytics.annualTrend(f)) {
                    rows.add(row("metric", "Trend " + t.period() + " market / client sales", "value", t.market(), "previous", t.client(), "change", t.sharePct()));
                }
            }
            case "portfolio" -> {
                cols = List.of(Col.text("name", "Product family"), Col.text("molecule", "Molecule"), Col.money("marketSales", "Market sales"),
                        Col.num("marketGrowthPct", "Market growth %"), Col.money("clientSales", "Client sales"),
                        Col.num("clientGrowthPct", "Client growth %"), Col.num("sharePct", "Client share %"),
                        Col.num("shareChangePp", "Share change pp"), Col.num("clientRank", "Client rank"), Col.text("position", "Position"),
                        Col.text("leader", "Leader"), Col.num("leaderSharePct", "Leader share %"), Col.num("competitors", "Competitors"),
                        Col.num("pricePerUnit", "Price / unit"), Col.num("priceChangePct", "Price change %"),
                        Col.num("opportunityScore", "Opportunity score"));
                rows = toMaps(analytics.portfolio(f));
            }
            case "competitors" -> {
                cols = List.of(Col.num("rank", "Rank"), Col.text("name", "Corporation"), Col.text("client", "Client"),
                        Col.money("sales", "Sales"), Col.money("salesPrev", "Prior year sales"), Col.num("growthPct", "Growth %"),
                        Col.num("sharePct", "Share %"), Col.num("shareChangePp", "Share change pp"), Col.num("families", "Families"),
                        Col.num("overlapFamilies", "Families shared with client"), Col.money("salesInClientFamilies", "Sales in client families"));
                rows = toMaps(analytics.corporations(f));
            }
            case "channels" -> {
                cols = List.of(Col.text("level", "Level"), Col.text("name", "Channel"), Col.money("value", "Sales"),
                        Col.money("previous", "Prior year"), Col.num("growthPct", "Growth %"), Col.num("sharePct", "Share of market %"),
                        Col.money("clientValue", "Client sales"), Col.num("clientSharePct", "Client share %"));
                rows = new ArrayList<>();
                for (var m : toMaps(analytics.breakdown(f, Dim.SUPER_CHANNEL))) { m.put("level", "Super channel"); rows.add(m); }
                for (var m : toMaps(analytics.breakdown(f, Dim.CHANNEL))) { m.put("level", "Channel"); rows.add(m); }
            }
            case "monthly-trend" -> {
                cols = List.of(Col.text("period", "Month"), Col.money("market", "Market sales"), Col.money("client", "Client sales"),
                        Col.num("sharePct", "Client share %"), Col.num("marketUnits", "Market units"), Col.num("clientUnits", "Client units"));
                rows = toMaps(analytics.monthlyTrend(f));
                sub = "Latest 12 months · " + scopeLabel(f);
            }
            case "risks" -> {
                cols = List.of(Col.text("severity", "Severity"), Col.text("type", "Type"), Col.text("family", "Family"),
                        Col.text("title", "Signal"), Col.text("detail", "Detail"), Col.num("metric", "Metric"));
                rows = toMaps(intelligence.risks(f));
            }
            case "records" -> {
                for (String c : explorer.columns()) {
                    cols.add(c.matches("^sales\\d{4}$") ? Col.money(c, "Sales MAT " + c.substring(5))
                            : c.matches("^units\\d{4}$") ? Col.num(c, "Units MAT " + c.substring(5)) : Col.text(c, label(c)));
                }
                rows = explorer.exportRows(new ExplorerService.ExplorerQuery(f, null, null, null, null, null, null), Math.min(maxRows, 50_000));
            }
            case "data-quality" -> {
                cols = List.of(Col.num("rowNo", "Source row"), Col.text("severity", "Severity"), Col.text("ruleCode", "Rule"),
                        Col.text("fieldName", "Field"), Col.text("fieldValue", "Value"), Col.text("message", "Message"),
                        Col.text("status", "Status"));
                rows = toMaps(imports.allIssues(batch.current()));
                sub = "Published batch " + batch.current();
            }
            case "audit-history" -> {
                cols = List.of(Col.text("changedAt", "When"), Col.text("changedBy", "Who"), Col.text("entityType", "Entity"),
                        Col.text("entityId", "ID"), Col.text("action", "Action"), Col.text("reason", "Reason"),
                        Col.text("before", "Before"), Col.text("after", "After"));
                rows = new ArrayList<>();
                for (var h : history.search(null, null, null, new PageRequestParams(0, Math.min(maxRows, 5000), null, true)).content()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("changedAt", h.changedAt());
                    m.put("changedBy", h.changedBy());
                    m.put("entityType", h.entityType());
                    m.put("entityId", h.entityId());
                    m.put("action", h.action());
                    m.put("reason", h.reason());
                    m.put("before", h.before() == null ? null : json.write(h.before()));
                    m.put("after", h.after() == null ? null : json.write(h.after()));
                    rows.add(m);
                }
                sub = "Most recent " + rows.size() + " entries";
            }
            default -> throw new ResourceNotFoundException("Report " + id + " not found");
        }
        int total = rows.size();
        if (rows.size() > maxRows) rows = rows.subList(0, maxRows);
        return new ReportData(d.id(), d.title(), sub, cols, rows, total);
    }

    public byte[] export(String id, MarketFilter f) throws IOException {
        ReportData r = build(id, f, 50_000);
        Long b = batch.currentOrNull();
        Map<String, Object> ds = b == null ? Map.of() : jdbc.queryForMap(
                "SELECT file_name, file_sha256, period_label, published_at FROM imp_batch WHERE id = :id", Map.of("id", b));
        try (XlsxWriter x = new XlsxWriter()) {
            x.sheet(r.title(), r.columns(), r.rows())
                    .about("Report", r.title())
                    .about("Scope", r.subtitle())
                    .about("Filters", json.write(f))
                    .about("Rows", r.rows().size())
                    .about("Source file", ds.get("file_name"))
                    .about("Source SHA-256", ds.get("file_sha256"))
                    .about("Dataset period", ds.get("period_label"))
                    .about("Dataset published", ds.get("published_at"))
                    .about("Generated by", CurrentUser.email())
                    .about("Generated at", LocalDateTime.now())
                    .about("Note", "Source: IQVIA National Sales Perspectives extract loaded into Strides Market Intelligence. "
                            + "Confidential: for internal Strides use only.");
            history.record("REPORT", null, "EXPORT", null, Map.of("report", id, "rows", r.rows().size()), null);
            return x.toBytes();
        }
    }

    private String scopeLabel(MarketFilter f) {
        List<String> parts = new ArrayList<>();
        if (f.familyIds() != null && !f.familyIds().isEmpty()) parts.add(f.familyIds().size() + " families");
        if (f.channelId() != null || f.superChannelId() != null) parts.add("channel filter");
        if (f.formId() != null) parts.add("form filter");
        if (f.marketType() != null) parts.add(f.marketType());
        if (f.corporationId() != null) parts.add("corporation filter");
        return parts.isEmpty() ? "all accessible data" : String.join(", ", parts);
    }

    private static String label(String key) {
        String s = key.replaceAll("([A-Z])", " $1");
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase();
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private List<Map<String, Object>> toMaps(List<?> items) {
        List<Map<String, Object>> out = new ArrayList<>(items.size());
        for (Object o : items) out.add(new LinkedHashMap<>(json.readMap(json.write(o))));
        return out;
    }
}
