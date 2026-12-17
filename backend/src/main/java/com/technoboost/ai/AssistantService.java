package com.technoboost.ai;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.Json;
import com.technoboost.common.PageRequestParams;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.exception.BadRequestException;
import com.technoboost.market.AnalyticsService;
import com.technoboost.market.AnalyticsService.CorporationRow;
import com.technoboost.market.AnalyticsService.FamilyRow;
import com.technoboost.market.AnalyticsService.Kpis;
import com.technoboost.market.AnalyticsService.NamedValue;
import com.technoboost.market.IntelligenceService;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketFilter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Question answering over the published dataset. The assistant is read-only:
 * it retrieves facts through the same analytics services (and so the same
 * row-level data scope) as the screens, returns those facts with their source
 * screens, and keeps the AI or rule-based interpretation in a separate field.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantService {

    private final AnalyticsService analytics;
    private final IntelligenceService intelligence;
    private final AiGateway gateway;
    private final NamedParameterJdbcTemplate jdbc;
    private final Json json;

    public record Fact(String metric, String value, String source) {
    }

    public record Source(String id, String title, String route, String description) {
    }

    public record Answer(Long interactionId, String question, String intent, Map<String, Object> entities,
                         String mode, String provider, String model, String modeReason,
                         List<Fact> data, List<Source> sources, String interpretation,
                         List<String> recommendations, boolean recommendationsRequireReview,
                         List<String> suggestions, String disclaimer, long latencyMs) {
    }

    private static final Pattern YEAR = Pattern.compile("\\b(20\\d{2})\\b");
    private static final Pattern WRITE_ACTION = Pattern.compile(
            "\\b(approve|reject|publish|delete|remove|modify|update|change|edit|set|create|insert|sign)\\b.*\\b(record|batch|import|request|master|data|row|sku|product|setting|user)s?\\b");

    private static final String DISCLAIMER = "Figures in 'Data' come directly from the published IQVIA dataset. "
            + "The interpretation is generated and may be incomplete; recommendations need review by a qualified person "
            + "before any decision. The assistant cannot change or approve records.";

    // ------------------------------------------------------------------ entry point

    public Answer ask(String question, MarketFilter base) {
        if (question == null || question.isBlank()) throw new BadRequestException("Ask a question");
        if (question.length() > 2000) throw new BadRequestException("Question is too long (max 2000 characters)");
        long t0 = System.currentTimeMillis();
        String q = question.trim();
        String lower = q.toLowerCase(Locale.ROOT);
        MarketFilter f = base == null ? MarketFilter.none() : base;
        Map<String, Object> entities = new LinkedHashMap<>();

        Matcher ym = YEAR.matcher(q);
        if (ym.find() && analytics.years().contains(Integer.parseInt(ym.group(1)))) {
            f = f.withYear(Integer.parseInt(ym.group(1)));
            entities.put("year", f.year());
        }
        Map<String, Object> opts = analytics.filterOptions();
        Map<String, Object> family = match(lower, castList(opts.get("families")));
        if (family != null) {
            entities.put("family", family.get("name"));
            f = f.withFamilies(List.of(((Number) family.get("id")).longValue()));
        }
        Map<String, Object> corp = match(lower, castList(opts.get("corporations")));
        if (corp != null && !Boolean.TRUE.equals(corp.get("client"))) entities.put("corporation", corp.get("name"));

        String intent = intent(lower, family != null, entities.containsKey("corporation"));
        Ctx ctx = new Ctx();
        if ("ACTION_REQUEST".equals(intent)) {
            ctx.narrative.add("I can only read and explain the data. Changes to master data, imports or approvals "
                    + "must be made by an authorised user on the Master Data, Imports or Approvals screens, and they go "
                    + "through maker-checker approval with an electronic signature.");
        } else {
            retrieve(intent, f, family, corp, ctx);
        }

        AiGateway.Status st = gateway.status();
        String mode = st.mode();
        String reason = st.reason();
        String interpretation = String.join(" ", ctx.narrative);
        String model = st.model();
        if (st.live() && !"ACTION_REQUEST".equals(intent) && !ctx.facts.isEmpty()) {
            try {
                AiProvider.Completion c = gateway.provider().complete(systemPrompt(), userPrompt(q, ctx), 1500);
                interpretation = c.text();
                model = c.model();
            } catch (Exception ex) {
                log.warn("AI provider call failed, falling back to rule-based summary: {}", ex.getMessage());
                mode = "DEMO";
                reason = "The AI provider could not be reached (" + ex.getClass().getSimpleName()
                        + "); showing the rule-based summary instead";
            }
        }
        if ("DEMO".equals(mode)) {
            interpretation = "[Demonstration mode: rule-based summary, no language model was called] " + interpretation;
        }
        long ms = System.currentTimeMillis() - t0;
        Long id = log(q, intent, interpretation, mode, st.provider(), model, ctx.sources, ms);
        return new Answer(id, q, intent, entities, mode, st.provider(), model, reason, ctx.facts, ctx.sources,
                interpretation, ctx.recommendations, !ctx.recommendations.isEmpty(), suggestions(intent), DISCLAIMER, ms);
    }

    // ------------------------------------------------------------------ intent and entities

    static String intent(String q, boolean hasFamily, boolean hasCorp) {
        if (WRITE_ACTION.matcher(q).find()) return "ACTION_REQUEST";
        if (containsAny(q, "quality", "issue", "error", "reconcil", "missing", "duplicate")) return "DATA_QUALITY";
        if (containsAny(q, "anomal", "spike", "unusual", "outlier", "sudden")) return "ANOMALY";
        if (containsAny(q, "forecast", "predict", "projection", "outlook", "next quarter", "next month", "next year")) return "FORECAST";
        if (containsAny(q, "risk", "threat", "losing", "lost share", "erosion", "exit")) return "RISK";
        if (containsAny(q, "opportunit", "priorit", "where should", "focus", "recommend", "white space", "whitespace")) return "OPPORTUNITY";
        if (containsAny(q, "channel", "retail", "mail order", "long term care", "clinic")) return "CHANNEL";
        if (hasCorp || containsAny(q, "competitor", "competition", "corporation", "rival", "market leader", "who leads")) return "COMPETITOR";
        if (hasFamily) return "FAMILY";
        return "OVERVIEW";
    }

    private static boolean containsAny(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    /** Longest name contained in the question (case-insensitive), to prefer "ABC XR TAB" over "ABC TAB". */
    private static Map<String, Object> match(String q, List<Map<String, Object>> rows) {
        Map<String, Object> best = null;
        int bestLen = 0;
        for (Map<String, Object> r : rows) {
            String name = String.valueOf(r.get("name")).toLowerCase(Locale.ROOT);
            String core = name.replaceAll("\\s+(ph corp|pharma|pharmaceuticals|inc\\.?|llc|ltd|corp)$", "").trim();
            for (String n : List.of(name, core)) {
                if (n.length() >= 4 && q.contains(n) && n.length() > bestLen) {
                    best = r;
                    bestLen = n.length();
                }
            }
        }
        return best;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(Object o) {
        return o == null ? List.of() : (List<Map<String, Object>>) o;
    }

    // ------------------------------------------------------------------ retrieval

    private static final class Ctx {
        final List<Fact> facts = new ArrayList<>();
        final List<Source> sources = new ArrayList<>();
        final List<String> narrative = new ArrayList<>();
        final List<String> recommendations = new ArrayList<>();

        String source(String title, String route, String desc) {
            String id = "S" + (sources.size() + 1);
            sources.add(new Source(id, title, route, desc));
            return id;
        }

        void fact(String metric, String value, String src) {
            facts.add(new Fact(metric, value, src));
        }
    }

    private void retrieve(String intent, MarketFilter f, Map<String, Object> family, Map<String, Object> corp, Ctx c) {
        Kpis k = analytics.kpis(f);
        String scope = family == null ? "the tracked market" : String.valueOf(family.get("name"));
        String sk = c.source("Executive dashboard KPIs", "/dashboard",
                "MAT " + k.year() + " vs MAT " + k.previousYear() + " for " + scope);
        c.fact("Period", k.periodLabel() + " (MAT " + k.year() + ")", sk);
        c.fact("Market sales", money(k.marketSales()) + " (" + pct(k.marketGrowthPct()) + " vs MAT " + k.previousYear() + ")", sk);
        c.fact(k.clientName() + " sales", money(k.clientSales()) + " (" + pct(k.clientGrowthPct()) + ")", sk);
        c.fact(k.clientName() + " value share", pct1(k.clientSharePct()) + " (" + pp(k.shareChangePp()) + ")", sk);
        if (k.clientRank() != null) c.fact(k.clientName() + " rank", "#" + k.clientRank() + " of " + k.corporations(), sk);

        switch (intent) {
            case "FAMILY" -> familyFacts(f, c);
            case "COMPETITOR" -> competitorFacts(f, corp, k, c);
            case "CHANNEL" -> channelFacts(f, k, c);
            case "FORECAST" -> forecastFacts(f, c);
            case "ANOMALY" -> anomalyFacts(f, c);
            case "RISK" -> riskFacts(f, c);
            case "OPPORTUNITY" -> opportunityFacts(f, c);
            case "DATA_QUALITY" -> dataQualityFacts(c);
            default -> overviewFacts(f, k, c);
        }
    }

    private void overviewFacts(MarketFilter f, Kpis k, Ctx c) {
        String s = c.source("Product family portfolio", "/portfolio", "Family-level market and client performance");
        c.fact("Families where " + k.clientName() + " leads", k.familiesLed() + " of " + k.familiesPresent() + " present ("
                + k.familiesTotal() + " tracked)", s);
        if (k.marketCagrPct() != null) c.fact("Market CAGR (all MAT years)", pct(k.marketCagrPct()), s);
        if (k.priceChangePct() != null) c.fact("Average price per unit change", pct(k.priceChangePct()), s);
        c.narrative.add(String.format(Locale.US, "In %s the tracked market was %s, %s on the prior year.",
                k.periodLabel(), money(k.marketSales()), dir(k.marketGrowthPct())));
        c.narrative.add(String.format(Locale.US, "%s sold %s (%s), giving a %s value share (%s)%s.",
                k.clientName(), money(k.clientSales()), dir(k.clientGrowthPct()), pct1(k.clientSharePct()),
                pp(k.shareChangePp()), k.clientRank() == null ? "" : " and rank #" + k.clientRank()));
        if (k.clientGrowthPct() != null && k.marketGrowthPct() != null) {
            c.narrative.add(k.clientGrowthPct() > k.marketGrowthPct()
                    ? "The client is outperforming the market." : "The client is trailing the market trend.");
        }
        opportunityFacts(f, c);
    }

    private void familyFacts(MarketFilter f, Ctx c) {
        List<FamilyRow> rows = analytics.portfolio(f);
        if (rows.isEmpty()) return;
        FamilyRow r = rows.get(0);
        String s = c.source("Family detail: " + r.name(), "/portfolio/" + r.id(), "Market, client and competitor figures");
        c.fact("Family market sales", money(r.marketSales()) + " (" + pct(r.marketGrowthPct()) + ")", s);
        c.fact("Client sales in family", money(r.clientSales()) + " (" + pct(r.clientGrowthPct()) + ")", s);
        c.fact("Client share", pct1(r.sharePct()) + " (" + pp(r.shareChangePp()) + ")", s);
        c.fact("Client position", r.position() + (r.clientRank() == null ? "" : " (rank #" + r.clientRank() + ")"), s);
        c.fact("Market leader", r.leader() + " with " + pct1(r.leaderSharePct()), s);
        c.fact("Competitors", String.valueOf(r.competitors()), s);
        if (r.priceChangePct() != null) c.fact("Price per unit change", pct(r.priceChangePct()), s);
        c.fact("Opportunity score", String.format(Locale.US, "%.0f / 100", r.opportunityScore()), s);
        c.narrative.add(String.format(Locale.US, "%s is a %s market (%s). The client is %s with %s share, %s.",
                r.name(), money(r.marketSales()), dir(r.marketGrowthPct()), r.position().toLowerCase().replace('_', ' '),
                pct1(r.sharePct()), pp(r.shareChangePp())));
        if (r.priceChangePct() != null && r.priceChangePct() < -5) {
            c.narrative.add("Price per unit fell " + pct(r.priceChangePct()) + ", which points to generic price erosion.");
        }
        try {
            IntelligenceService.Forecast fc = intelligence.forecast(f, true, 3);
            String sf = c.source("Client forecast for " + r.name(), "/intelligence", fc.method());
            fc.points().stream().filter(p -> p.forecast() != null && p.actual() == null).limit(3)
                    .forEach(p -> c.fact("Forecast " + p.period(), money(p.forecast()) + " (range " + money(p.lower())
                            + " to " + money(p.upper()) + ")", sf));
        } catch (Exception ignored) {
            // not enough history for this family
        }
    }

    private void competitorFacts(MarketFilter f, Map<String, Object> corp, Kpis k, Ctx c) {
        List<CorporationRow> rows = analytics.corporations(f);
        String s = c.source("Competitor landscape", "/competitors", "Corporations ranked by MAT sales");
        rows.stream().limit(5).forEach(r -> c.fact("#" + r.rank() + " " + r.name(),
                money(r.sales()) + ", share " + pct1(r.sharePct()) + " (" + pp(r.shareChangePp()) + "), growth " + pct(r.growthPct()), s));
        if (corp != null) {
            rows.stream().filter(r -> r.id().equals(((Number) corp.get("id")).longValue())).findFirst().ifPresent(r -> {
                String sc = c.source("Corporation detail: " + r.name(), "/competitors/" + r.id(), "Head-to-head with client");
                c.fact(r.name() + " sales", money(r.sales()) + " (" + pct(r.growthPct()) + ")", sc);
                c.fact(r.name() + " overlap with client", r.overlapFamilies() + " shared families; "
                        + money(r.salesInClientFamilies()) + " sales in client families", sc);
                c.narrative.add(String.format(Locale.US, "%s ranks #%d with %s share and competes with %s in %d families.",
                        r.name(), r.rank(), pct1(r.sharePct()), k.clientName(), r.overlapFamilies()));
            });
        }
        CorporationRow gainer = rows.stream().filter(r -> r.shareChangePp() != null)
                .max(Comparator.comparing(CorporationRow::shareChangePp)).orElse(null);
        if (gainer != null) {
            c.fact("Largest share gainer", gainer.name() + " " + pp(gainer.shareChangePp()), s);
            c.narrative.add(gainer.name() + " gained the most share (" + pp(gainer.shareChangePp()) + ").");
        }
        if (!rows.isEmpty()) c.narrative.add(0, rows.get(0).name() + " leads the market with " + pct1(rows.get(0).sharePct()) + " share.");
    }

    private void channelFacts(MarketFilter f, Kpis k, Ctx c) {
        List<NamedValue> rows = analytics.breakdown(f, Dim.CHANNEL);
        String s = c.source("Channel analysis", "/channels", "Sales and client share by IQVIA channel");
        rows.stream().limit(8).forEach(r -> c.fact(r.name(), money(r.value()) + " (" + pct(r.growthPct()) + "), client share "
                + pct1(r.clientSharePct()), s));
        rows.stream().filter(r -> r.clientSharePct() != null).max(Comparator.comparing(NamedValue::clientSharePct))
                .ifPresent(r -> c.narrative.add(k.clientName() + " is strongest in " + r.name() + " (" + pct1(r.clientSharePct()) + " share)."));
        rows.stream().filter(r -> r.growthPct() != null).max(Comparator.comparing(NamedValue::growthPct))
                .ifPresent(r -> c.narrative.add("The fastest-growing channel is " + r.name() + " (" + pct(r.growthPct()) + ")."));
    }

    private void forecastFacts(MarketFilter f, Ctx c) {
        for (boolean client : new boolean[]{false, true}) {
            IntelligenceService.Forecast fc = intelligence.forecast(f, client, 6);
            String s = c.source((client ? "Client" : "Market") + " sales forecast", "/intelligence",
                    fc.method() + (fc.weekAdjusted() ? ", 4-4-5 week adjusted" : "") + String.format(Locale.US, ", R² %.2f", fc.rSquared()));
            fc.points().stream().filter(p -> p.actual() == null && p.forecast() != null).limit(6)
                    .forEach(p -> c.fact((client ? "Client " : "Market ") + p.period(), money(p.forecast()) + " (95% range "
                            + money(p.lower()) + " to " + money(p.upper()) + ")", s));
            if (fc.note() != null) c.narrative.add(fc.note());
        }
        c.narrative.add("The forecast is a statistical trend line on 12 months of history; it does not model launches, "
                + "supply events or pricing actions, so treat it as a baseline.");
    }

    private void anomalyFacts(MarketFilter f, Ctx c) {
        List<IntelligenceService.Anomaly> rows = intelligence.anomalies(f, 8);
        String s = c.source("Anomaly detection", "/intelligence", "Week-adjusted z-score and month-on-month swing tests");
        rows.forEach(a -> c.fact(a.family() + " · " + a.month() + " (" + a.series() + ")", money(a.value()) + " vs expected "
                + money(a.expected()) + String.format(Locale.US, ", z=%.1f, %s", a.zScore(), a.severity()), s));
        c.narrative.add(rows.isEmpty() ? "No anomalies passed the configured thresholds."
                : rows.size() + " unusual monthly movements passed the thresholds; the largest is in " + rows.get(0).family()
                + " in " + rows.get(0).month() + ".");
        if (!rows.isEmpty()) c.recommendations.add("Check the source data and recent market events for "
                + rows.get(0).family() + " in " + rows.get(0).month() + " before using it in reporting.");
    }

    private void riskFacts(MarketFilter f, Ctx c) {
        List<IntelligenceService.Risk> rows = intelligence.risks(f);
        String s = c.source("Risk signals", "/intelligence", "Share loss, decline, price erosion, exits and new entrants");
        rows.stream().limit(8).forEach(r -> c.fact(r.severity() + " · " + r.type(), r.title() + ": " + r.detail(), s));
        long high = rows.stream().filter(r -> "HIGH".equals(r.severity())).count();
        c.narrative.add(rows.isEmpty() ? "No risk signals were raised for this selection."
                : rows.size() + " risk signals were raised, " + high + " of them high severity.");
        rows.stream().filter(r -> "HIGH".equals(r.severity())).limit(3)
                .forEach(r -> c.recommendations.add("Review " + (r.family() == null ? "the market" : r.family()) + ": " + r.title()));
    }

    private void opportunityFacts(MarketFilter f, Ctx c) {
        List<FamilyRow> rows = new ArrayList<>(analytics.portfolio(f));
        rows.sort(Comparator.comparing(FamilyRow::opportunityScore).reversed());
        String s = c.source("Opportunity ranking", "/portfolio",
                "Score = 35% market size, 25% market growth, 25% share headroom, 15% client momentum");
        rows.stream().limit(5).forEach(r -> c.fact("Opportunity: " + r.name(), String.format(Locale.US, "score %.0f, market %s (%s), client share %s, %s",
                r.opportunityScore(), money(r.marketSales()), pct(r.marketGrowthPct()), pct1(r.sharePct()), r.position()), s));
        if (!rows.isEmpty()) {
            c.narrative.add("The highest-scoring opportunities are " + String.join(", ",
                    rows.stream().limit(3).map(FamilyRow::name).toList()) + ".");
            rows.stream().limit(3).forEach(r -> c.recommendations.add("Assess " + r.name() + " for portfolio focus ("
                    + r.position().toLowerCase().replace('_', ' ') + ", share " + pct1(r.sharePct()) + ")."));
        }
    }

    @SuppressWarnings("unchecked")
    private void dataQualityFacts(Ctx c) {
        Map<String, Object> dq = intelligence.dataQuality();
        String s = c.source("Data quality", "/data-quality", "Validation results of the published import");
        dq.forEach((key, v) -> {
            if (v instanceof Number || v instanceof String) c.fact(key, String.valueOf(v), s);
        });
        Object rules = dq.get("rules");
        if (rules instanceof List<?> l) {
            for (Object o : l.stream().limit(8).toList()) {
                if (o instanceof Map<?, ?> m) c.fact("Rule " + m.get("rule"), m.get("count") + " (" + m.get("severity") + ")", s);
            }
        }
        c.narrative.add("Rejected rows are excluded from analytics and listed with their rule on the Data Quality screen; "
                + "warnings are loaded and flagged.");
    }

    // ------------------------------------------------------------------ prompts

    private static String systemPrompt() {
        return """
                You are the market intelligence assistant for Strides Pharma, analysing IQVIA US generic market data \
                (moving annual totals and monthly sales). Answer only from the DATA provided in the user message. \
                Cite the source id in square brackets after each figure, for example [S1]. If the data does not answer \
                the question, say what is missing instead of guessing. Do not invent numbers, products or events. \
                Keep the answer under 180 words, in plain business English. Do not give medical, legal or investment advice. \
                You cannot approve, change or delete any record; if asked, say that changes go through the approval workflow. \
                End with at most three suggested next steps, each starting with "Suggested:"; a person must review them.""";
    }

    private String userPrompt(String q, Ctx c) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sources", c.sources);
        payload.put("data", c.facts);
        return "QUESTION:\n" + q + "\n\nDATA (JSON):\n" + json.write(payload);
    }

    private static List<String> suggestions(String intent) {
        return switch (intent) {
            case "FAMILY" -> List.of("Who are the main competitors in this family?", "What is the forecast for this family?");
            case "COMPETITOR" -> List.of("Which families carry the most risk?", "Where are our biggest opportunities?");
            case "FORECAST" -> List.of("Are there anomalies in the monthly data?", "How is our share trending?");
            case "RISK" -> List.of("Where are our biggest opportunities?", "Which competitor gained the most share?");
            default -> List.of("Where are our biggest opportunities?", "Which families carry the most risk?",
                    "How are we performing by channel?", "Show data quality issues in the latest import");
        };
    }

    // ------------------------------------------------------------------ logging & history

    private Long log(String q, String intent, String answer, String mode, String provider, String model,
                     List<Source> sources, long ms) {
        try {
            return jdbc.queryForObject("""
                    INSERT INTO ai_interaction (user_id, user_email, question, intent, answer, mode, provider, model, sources, latency_ms, created_at)
                    VALUES (:uid, :email, :q, :intent, :a, :mode, :p, :m, :s, :ms, :now) RETURNING id""",
                    new MapSqlParameterSource().addValue("uid", CurrentUser.id()).addValue("email", CurrentUser.email())
                            .addValue("q", q).addValue("intent", intent).addValue("a", answer).addValue("mode", mode)
                            .addValue("p", provider).addValue("m", model).addValue("s", json.write(sources))
                            .addValue("ms", ms).addValue("now", LocalDateTime.now()), Long.class);
        } catch (Exception e) {
            log.warn("Could not log AI interaction: {}", e.getMessage());
            return null;
        }
    }

    public PagedResponse<Map<String, Object>> history(boolean all, PageRequestParams p) {
        MapSqlParameterSource ps = new MapSqlParameterSource().addValue("uid", CurrentUser.id())
                .addValue("lim", p.size()).addValue("off", p.offset());
        String where = all ? "" : " WHERE user_id = :uid";
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM ai_interaction" + where, ps, Long.class);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, user_email AS "user", question, intent, answer, mode, provider, model, latency_ms AS "latencyMs",
                       created_at AS "createdAt" FROM ai_interaction""" + where + " ORDER BY id DESC LIMIT :lim OFFSET :off", ps);
        int pages = (int) Math.ceil(total / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), total, pages, p.page() + 1 >= pages);
    }

    // ------------------------------------------------------------------ formatting

    static String money(Double v) {
        if (v == null) return "n/a";
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.US, "$%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.US, "$%.1fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.US, "$%.0fK", v / 1e3);
        return String.format(Locale.US, "$%.0f", v);
    }

    static String pct(Double v) {
        return v == null ? "n/a" : String.format(Locale.US, "%+.1f%%", v);
    }

    static String pct1(Double v) {
        return v == null ? "n/a" : String.format(Locale.US, "%.1f%%", v);
    }

    static String pp(Double v) {
        return v == null ? "n/a" : String.format(Locale.US, "%+.1f pp", v);
    }

    private static String dir(Double g) {
        if (g == null) return "with no prior-year comparison";
        return (g >= 0 ? "up " : "down ") + String.format(Locale.US, "%.1f%%", Math.abs(g));
    }
}
