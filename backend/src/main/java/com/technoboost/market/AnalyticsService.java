package com.technoboost.market;

import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketCube.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Business analytics over the published dataset: KPIs, portfolio (Strides
 * product families), competitors, channels and trends. All calculations are
 * deterministic and documented in docs/BUSINESS_REQUIREMENTS.md §6.
 */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final MarketCube cube;
    private final BatchContext batch;
    private final NamedParameterJdbcTemplate jdbc;

    // ------------------------------------------------------------------ records

    public record Kpis(int year, int previousYear, String periodLabel, double marketSales, double marketSalesPrev,
                       Double marketGrowthPct, double clientSales, double clientSalesPrev, Double clientGrowthPct,
                       Double clientSharePct, Double clientSharePrevPct, Double shareChangePp, Integer clientRank,
                       int corporations, double marketUnits, double marketUnitsPrev, Double unitGrowthPct,
                       Double pricePerUnit, Double pricePerUnitPrev, Double priceChangePct, int familiesLed,
                       int familiesPresent, int familiesTotal, Double marketCagrPct, Double clientCagrPct,
                       String clientName) {
    }

    public record TrendPoint(String period, double market, double client, Double sharePct, double marketUnits,
                             double clientUnits) {
    }

    public record NamedValue(Long id, String name, double value, double previous, Double growthPct, Double sharePct,
                             double clientValue, Double clientSharePct) {
    }

    public record FamilyRow(Long id, String name, String molecule, double marketSales, double marketSalesPrev,
                            Double marketGrowthPct, double clientSales, double clientSalesPrev, Double clientGrowthPct,
                            Double sharePct, Double sharePrevPct, Double shareChangePp, Integer clientRank,
                            String leader, Double leaderSharePct, int competitors, double units, Double pricePerUnit,
                            Double priceChangePct, Double marketCagrPct, double opportunityScore, String position,
                            List<Double> sparkline) {
    }

    public record CorporationRow(Long id, String name, boolean client, double sales, double salesPrev,
                                 Double growthPct, Double sharePct, Double shareChangePp, int rank, int families,
                                 int overlapFamilies, double salesInClientFamilies, double units) {
    }

    public record Dashboard(Kpis kpis, List<TrendPoint> annualTrend, List<TrendPoint> monthlyTrend,
                            List<FamilyRow> topFamilies, List<CorporationRow> topCompetitors,
                            List<NamedValue> superChannels, List<NamedValue> channels, List<NamedValue> forms,
                            List<NamedValue> marketTypes, Map<String, Long> lifecycle) {
    }

    // ------------------------------------------------------------------ helpers

    public int year(MarketFilter f) {
        long b = batch.current();
        List<Integer> years = batch.years(b);
        if (f != null && f.year() != null && years.contains(f.year())) return f.year();
        return batch.latestYear(b);
    }

    public List<Integer> years() {
        return batch.years(batch.current());
    }

    public List<LocalDate> months() {
        return batch.months(batch.current());
    }

    public long clientId() {
        return batch.clientCorporationId();
    }

    public String clientName() {
        List<String> n = jdbc.queryForList("SELECT name FROM md_corporation WHERE id = :id", Map.of("id", clientId()), String.class);
        return n.isEmpty() ? "Client" : n.get(0);
    }

    static Double pct(double cur, double prev) {
        return prev == 0 ? null : (cur - prev) / prev * 100.0;
    }

    static Double share(double part, double whole) {
        return whole == 0 ? null : part / whole * 100.0;
    }

    static Double cagr(double first, double last, int years) {
        if (first <= 0 || last <= 0 || years <= 0) return null;
        return (Math.pow(last / first, 1.0 / years) - 1) * 100.0;
    }

    private String periodLabel(int year) {
        return periodName(year);
    }

    /**
     * Display name of a period of the current dataset: "MAT Dec 2025" for a MAT year, or the
     * file's own label (e.g. "Nov 2025 to Dec 2025 (2 months)") when it holds less than a year.
     */
    public String periodName(int year) {
        long b = batch.current();
        List<Map<String, Object>> r = jdbc.queryForList("SELECT period_label FROM imp_batch WHERE id = :id", Map.of("id", b));
        String label = r.isEmpty() ? null : (String) r.get(0).get("period_label");
        List<Integer> ys = batch.years(b);
        if (label == null || ys.isEmpty()) return "MAT " + year;
        String latest = String.valueOf(ys.get(ys.size() - 1));
        if (label.startsWith("MAT ") && label.endsWith(latest)) {
            return label.substring(0, label.length() - latest.length()) + year;
        }
        return String.valueOf(year).equals(latest) && !label.startsWith("MAT ") ? label : "MAT " + year;
    }

    // ------------------------------------------------------------------ KPIs & dashboard

    public Kpis kpis(MarketFilter f) {
        int y = year(f);
        int py = y - 1;
        List<Integer> years = years();
        long client = clientId();
        List<Row> corps = cube.annual(f, Dim.CORPORATION);
        double market = corps.stream().mapToDouble(r -> r.sales(y)).sum();
        double marketPrev = corps.stream().mapToDouble(r -> r.sales(py)).sum();
        double units = corps.stream().mapToDouble(r -> r.units(y)).sum();
        double unitsPrev = corps.stream().mapToDouble(r -> r.units(py)).sum();
        Optional<Row> c = corps.stream().filter(r -> r.id(Dim.CORPORATION) == client).findFirst();
        double cs = c.map(r -> r.sales(y)).orElse(0.0);
        double csp = c.map(r -> r.sales(py)).orElse(0.0);
        List<Row> ranked = corps.stream().filter(r -> r.sales(y) > 0)
                .sorted(Comparator.comparingDouble((Row r) -> r.sales(y)).reversed()).toList();
        Integer rank = null;
        for (int i = 0; i < ranked.size(); i++) if (ranked.get(i).id(Dim.CORPORATION) == client) rank = i + 1;

        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        Map<Long, List<Row>> byFamily = famCorp.stream().collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY)));
        int led = 0;
        int present = 0;
        for (List<Row> rows : byFamily.values()) {
            Row top = rows.stream().max(Comparator.comparingDouble(r -> r.sales(y))).orElse(null);
            if (top != null && top.sales(y) > 0 && top.id(Dim.CORPORATION) == client) led++;
            if (rows.stream().anyMatch(r -> r.id(Dim.CORPORATION) == client && r.sales(y) > 0)) present++;
        }
        int first = years.get(0);
        double marketFirst = corps.stream().mapToDouble(r -> r.sales(first)).sum();
        double clientFirst = c.map(r -> r.sales(first)).orElse(0.0);
        Double ppu = units == 0 ? null : market / units;
        Double ppuPrev = unitsPrev == 0 ? null : marketPrev / unitsPrev;
        return new Kpis(y, py, periodLabel(y), market, marketPrev, pct(market, marketPrev), cs, csp, pct(cs, csp),
                share(cs, market), share(csp, marketPrev),
                share(cs, market) == null || share(csp, marketPrev) == null ? null : share(cs, market) - share(csp, marketPrev),
                rank, ranked.size(), units, unitsPrev, pct(units, unitsPrev), ppu, ppuPrev,
                ppu == null || ppuPrev == null ? null : pct(ppu, ppuPrev), led, present, byFamily.size(),
                cagr(marketFirst, market, y - first), cagr(clientFirst, cs, y - first), clientName());
    }

    public List<TrendPoint> annualTrend(MarketFilter f) {
        long client = clientId();
        List<Row> corps = cube.annual(f, Dim.CORPORATION);
        List<TrendPoint> out = new ArrayList<>();
        for (int y : years()) {
            double m = corps.stream().mapToDouble(r -> r.sales(y)).sum();
            double mu = corps.stream().mapToDouble(r -> r.units(y)).sum();
            double c = corps.stream().filter(r -> r.id(Dim.CORPORATION) == client).mapToDouble(r -> r.sales(y)).sum();
            double cu = corps.stream().filter(r -> r.id(Dim.CORPORATION) == client).mapToDouble(r -> r.units(y)).sum();
            out.add(new TrendPoint(periodName(y), m, c, share(c, m), mu, cu));
        }
        return out;
    }

    public List<TrendPoint> monthlyTrend(MarketFilter f) {
        long client = clientId();
        List<Row> corps = cube.monthly(f, Dim.CORPORATION);
        List<TrendPoint> out = new ArrayList<>();
        for (LocalDate m : months()) {
            double mk = 0, cl = 0, mu = 0, cu = 0;
            for (Row r : corps) {
                MarketCube.Measures v = r.months.get(m);
                if (v == null) continue;
                mk += v.sales;
                mu += v.units;
                if (r.id(Dim.CORPORATION) == client) {
                    cl += v.sales;
                    cu += v.units;
                }
            }
            out.add(new TrendPoint(m.toString().substring(0, 7), mk, cl, share(cl, mk), mu, cu));
        }
        return out;
    }

    /** Market and client values for one or two dimensions (e.g. channel mix). */
    public List<NamedValue> breakdown(MarketFilter f, Dim dim) {
        int y = year(f);
        long client = clientId();
        List<Row> market = cube.annual(f, dim);
        List<Row> clientRows = cube.annual(f.withCorporation(client), dim);
        Map<Long, Row> cm = clientRows.stream().collect(Collectors.toMap(r -> r.id(dim), r -> r, (a, b) -> a));
        double total = market.stream().mapToDouble(r -> r.sales(y)).sum();
        return market.stream().map(r -> {
            Row c = cm.get(r.id(dim));
            double cv = c == null ? 0 : c.sales(y);
            return new NamedValue(r.id(dim), r.label(dim), r.sales(y), r.sales(y - 1), pct(r.sales(y), r.sales(y - 1)),
                    share(r.sales(y), total), cv, share(cv, r.sales(y)));
        }).filter(v -> v.value() > 0 || v.previous() > 0)
                .sorted(Comparator.comparingDouble(NamedValue::value).reversed()).toList();
    }

    public Dashboard dashboard(MarketFilter f) {
        List<FamilyRow> families = portfolio(f);
        return new Dashboard(kpis(f), annualTrend(f), monthlyTrend(f),
                families.stream().sorted(Comparator.comparingDouble(FamilyRow::marketSales).reversed()).limit(12).toList(),
                corporations(f).stream().limit(10).toList(),
                breakdown(f, Dim.SUPER_CHANNEL), breakdown(f, Dim.CHANNEL), breakdown(f, Dim.FORM),
                breakdown(f, Dim.MARKET_TYPE), lifecycle(f));
    }

    public Map<String, Long> lifecycle(MarketFilter f) {
        var w = cube.where(f);
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.query("SELECT COALESCE(r.lifecycle_status,'UNKNOWN') AS s, COUNT(*) AS n FROM mkt_record r" + w.sql()
                + " GROUP BY 1 ORDER BY 2 DESC", w.params(), rs -> {
            out.put(rs.getString("s"), rs.getLong("n"));
        });
        return out;
    }

    // ------------------------------------------------------------------ portfolio

    public List<FamilyRow> portfolio(MarketFilter f) {
        int y = year(f);
        int py = y - 1;
        long client = clientId();
        List<Integer> years = years();
        int first = years.get(0);
        Map<Long, String> molecules = new HashMap<>();
        jdbc.query("SELECT pf.id, m.name FROM md_product_family pf JOIN md_molecule m ON m.id = pf.molecule_id", Map.of(), rs -> {
            molecules.put(rs.getLong(1), rs.getString(2));
        });
        Map<Long, List<Row>> byFamily = cube.annual(f, Dim.FAMILY, Dim.CORPORATION).stream()
                .collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY), LinkedHashMap::new, Collectors.toList()));

        List<FamilyRow> rows = new ArrayList<>();
        for (Map.Entry<Long, List<Row>> e : byFamily.entrySet()) {
            List<Row> list = e.getValue();
            String name = list.get(0).label(Dim.FAMILY);
            double market = list.stream().mapToDouble(r -> r.sales(y)).sum();
            double marketPrev = list.stream().mapToDouble(r -> r.sales(py)).sum();
            double marketFirst = list.stream().mapToDouble(r -> r.sales(first)).sum();
            double units = list.stream().mapToDouble(r -> r.units(y)).sum();
            double unitsPrev = list.stream().mapToDouble(r -> r.units(py)).sum();
            Row c = list.stream().filter(r -> r.id(Dim.CORPORATION) == client).findFirst().orElse(null);
            double cs = c == null ? 0 : c.sales(y);
            double csp = c == null ? 0 : c.sales(py);
            List<Row> ranked = list.stream().filter(r -> r.sales(y) > 0)
                    .sorted(Comparator.comparingDouble((Row r) -> r.sales(y)).reversed()).toList();
            Integer rank = null;
            for (int i = 0; i < ranked.size(); i++) if (ranked.get(i).id(Dim.CORPORATION) == client) rank = i + 1;
            Row leader = ranked.isEmpty() ? null : ranked.get(0);
            Double sh = share(cs, market);
            Double shp = share(csp, marketPrev);
            Double ppu = units == 0 ? null : market / units;
            Double ppuPrev = unitsPrev == 0 ? null : marketPrev / unitsPrev;
            List<Double> spark = years.stream().map(yy -> list.stream().mapToDouble(r -> r.sales(yy)).sum()).toList();
            String position = rank == null ? (csp > 0 ? "EXITED" : "NOT_PRESENT")
                    : rank == 1 ? "LEADER" : rank <= 3 ? "CHALLENGER" : "FOLLOWER";
            rows.add(new FamilyRow(e.getKey(), name, molecules.get(e.getKey()), market, marketPrev, pct(market, marketPrev),
                    cs, csp, pct(cs, csp), sh, shp, sh == null || shp == null ? null : sh - shp, rank,
                    leader == null ? null : leader.label(Dim.CORPORATION), leader == null ? null : share(leader.sales(y), market),
                    ranked.size(), units, ppu, ppu == null || ppuPrev == null ? null : pct(ppu, ppuPrev),
                    cagr(marketFirst, market, y - first), 0, position, spark));
        }
        return scoreOpportunities(rows);
    }

    /**
     * Opportunity score (0–100, heuristic, proposed enhancement):
     * 35% market-size percentile + 25% growth percentile + 25% share gap + 15% low competitor intensity.
     */
    private List<FamilyRow> scoreOpportunities(List<FamilyRow> rows) {
        List<Double> sizes = rows.stream().map(FamilyRow::marketSales).sorted().toList();
        List<Double> growths = rows.stream().map(r -> r.marketGrowthPct() == null ? 0 : r.marketGrowthPct()).sorted().toList();
        List<Double> comps = rows.stream().map(r -> (double) r.competitors()).sorted().toList();
        List<FamilyRow> out = new ArrayList<>();
        for (FamilyRow r : rows) {
            double size = percentile(sizes, r.marketSales());
            double growth = percentile(growths, r.marketGrowthPct() == null ? 0 : r.marketGrowthPct());
            double gap = 1 - (r.sharePct() == null ? 0 : r.sharePct() / 100.0);
            double lowComp = 1 - percentile(comps, r.competitors());
            double score = Math.round((35 * size + 25 * growth + 25 * gap + 15 * lowComp) * 10) / 10.0;
            out.add(new FamilyRow(r.id(), r.name(), r.molecule(), r.marketSales(), r.marketSalesPrev(), r.marketGrowthPct(),
                    r.clientSales(), r.clientSalesPrev(), r.clientGrowthPct(), r.sharePct(), r.sharePrevPct(), r.shareChangePp(),
                    r.clientRank(), r.leader(), r.leaderSharePct(), r.competitors(), r.units(), r.pricePerUnit(),
                    r.priceChangePct(), r.marketCagrPct(), score, r.position(), r.sparkline()));
        }
        out.sort(Comparator.comparingDouble(FamilyRow::marketSales).reversed());
        return out;
    }

    private static double percentile(List<Double> sorted, double v) {
        if (sorted.size() <= 1) return 0.5;
        int below = 0;
        for (double s : sorted) if (s < v) below++;
        return below / (double) (sorted.size() - 1);
    }

    public Map<String, Object> family(long familyId, MarketFilter f) {
        MarketFilter ff = f.withFamilies(List.of(familyId));
        if (cube.effectiveFamilies(List.of(familyId)).isEmpty()) {
            throw new ResourceNotFoundException("Product family", "id", familyId);
        }
        FamilyRow row = portfolio(ff).stream().filter(r -> r.id() == familyId).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Product family", "id", familyId));
        int y = year(f);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("family", row);
        out.put("kpis", kpis(ff));
        out.put("competitors", corporations(ff));
        out.put("annualTrend", annualTrend(ff));
        out.put("monthlyTrend", monthlyTrend(ff));
        out.put("channels", breakdown(ff, Dim.CHANNEL));
        out.put("superChannels", breakdown(ff, Dim.SUPER_CHANNEL));
        out.put("forms", breakdown(ff, Dim.FORM));
        out.put("marketTypes", breakdown(ff, Dim.MARKET_TYPE));
        out.put("lifecycle", lifecycle(ff));
        List<Map<String, Object>> skus = cube.annual(ff, Dim.SKU, Dim.CORPORATION).stream()
                .filter(r -> r.sales(y) > 0 || r.sales(y - 1) > 0)
                .sorted(Comparator.comparingDouble((Row r) -> r.sales(y)).reversed()).limit(50)
                .map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("skuId", r.id(Dim.SKU));
                    m.put("sku", r.label(Dim.SKU));
                    m.put("corporation", r.label(Dim.CORPORATION));
                    m.put("client", r.id(Dim.CORPORATION) == clientId());
                    m.put("sales", r.sales(y));
                    m.put("salesPrev", r.sales(y - 1));
                    m.put("growthPct", pct(r.sales(y), r.sales(y - 1)));
                    m.put("units", r.units(y));
                    return m;
                }).toList();
        out.put("topSkus", skus);
        return out;
    }

    // ------------------------------------------------------------------ competitors

    public List<CorporationRow> corporations(MarketFilter f) {
        int y = year(f);
        int py = y - 1;
        long client = clientId();
        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        double total = famCorp.stream().mapToDouble(r -> r.sales(y)).sum();
        double totalPrev = famCorp.stream().mapToDouble(r -> r.sales(py)).sum();
        java.util.Set<Long> clientFamilies = famCorp.stream()
                .filter(r -> r.id(Dim.CORPORATION) == client && r.sales(y) > 0).map(r -> r.id(Dim.FAMILY))
                .collect(Collectors.toSet());
        Map<Long, List<Row>> byCorp = famCorp.stream().collect(Collectors.groupingBy(r -> r.id(Dim.CORPORATION)));
        List<CorporationRow> rows = new ArrayList<>();
        for (Map.Entry<Long, List<Row>> e : byCorp.entrySet()) {
            List<Row> list = e.getValue();
            double s = list.stream().mapToDouble(r -> r.sales(y)).sum();
            double sp = list.stream().mapToDouble(r -> r.sales(py)).sum();
            if (s == 0 && sp == 0) continue;
            int fams = (int) list.stream().filter(r -> r.sales(y) > 0).count();
            int overlap = (int) list.stream().filter(r -> r.sales(y) > 0 && clientFamilies.contains(r.id(Dim.FAMILY))).count();
            double inClient = list.stream().filter(r -> clientFamilies.contains(r.id(Dim.FAMILY))).mapToDouble(r -> r.sales(y)).sum();
            Double sh = share(s, total);
            Double shp = share(sp, totalPrev);
            rows.add(new CorporationRow(e.getKey(), list.get(0).label(Dim.CORPORATION), e.getKey() == client, s, sp, pct(s, sp),
                    sh, sh == null || shp == null ? null : sh - shp, 0, fams, overlap, inClient,
                    list.stream().mapToDouble(r -> r.units(y)).sum()));
        }
        rows.sort(Comparator.comparingDouble(CorporationRow::sales).reversed());
        List<CorporationRow> ranked = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            CorporationRow r = rows.get(i);
            ranked.add(new CorporationRow(r.id(), r.name(), r.client(), r.sales(), r.salesPrev(), r.growthPct(), r.sharePct(),
                    r.shareChangePp(), r.sales() > 0 ? i + 1 : 0, r.families(), r.overlapFamilies(), r.salesInClientFamilies(), r.units()));
        }
        return ranked;
    }

    public Map<String, Object> corporation(long corporationId, MarketFilter f) {
        int y = year(f);
        long client = clientId();
        CorporationRow row = corporations(f).stream().filter(r -> r.id() == corporationId).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Corporation", "id", corporationId));
        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        Map<Long, List<Row>> byFamily = famCorp.stream().collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY)));
        List<Map<String, Object>> families = new ArrayList<>();
        for (List<Row> list : byFamily.values()) {
            Row corp = list.stream().filter(r -> r.id(Dim.CORPORATION) == corporationId).findFirst().orElse(null);
            if (corp == null || (corp.sales(y) == 0 && corp.sales(y - 1) == 0)) continue;
            double market = list.stream().mapToDouble(r -> r.sales(y)).sum();
            double marketPrev = list.stream().mapToDouble(r -> r.sales(y - 1)).sum();
            double cl = list.stream().filter(r -> r.id(Dim.CORPORATION) == client).mapToDouble(r -> r.sales(y)).sum();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("familyId", corp.id(Dim.FAMILY));
            m.put("family", corp.label(Dim.FAMILY));
            m.put("sales", corp.sales(y));
            m.put("salesPrev", corp.sales(y - 1));
            m.put("growthPct", pct(corp.sales(y), corp.sales(y - 1)));
            m.put("sharePct", share(corp.sales(y), market));
            m.put("sharePrevPct", share(corp.sales(y - 1), marketPrev));
            m.put("clientSales", cl);
            m.put("clientSharePct", share(cl, market));
            m.put("marketSales", market);
            families.add(m);
        }
        families.sort(Comparator.comparingDouble(m -> -((Double) m.get("sales"))));
        MarketFilter cf = f.withCorporation(corporationId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("corporation", row);
        out.put("families", families);
        out.put("annualTrend", annualTrend(cf).stream().map(t -> Map.of("period", t.period(), "sales", t.market(), "units", t.marketUnits())).toList());
        out.put("monthlyTrend", monthlyTrend(cf).stream().map(t -> Map.of("period", t.period(), "sales", t.market())).toList());
        out.put("channels", breakdown(cf, Dim.CHANNEL));
        List<String> manufacturers = jdbc.queryForList("SELECT name FROM md_manufacturer WHERE corporation_id = :id ORDER BY name",
                Map.of("id", corporationId), String.class);
        out.put("manufacturers", manufacturers);
        return out;
    }

    // ------------------------------------------------------------------ channels

    public Map<String, Object> channels(MarketFilter f) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("superChannels", breakdown(f, Dim.SUPER_CHANNEL));
        out.put("channels", breakdown(f, Dim.CHANNEL));
        long client = clientId();
        List<Row> monthly = cube.monthly(f, Dim.SUPER_CHANNEL, Dim.CORPORATION);
        List<Map<String, Object>> series = new ArrayList<>();
        for (LocalDate m : months()) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("period", m.toString().substring(0, 7));
            for (Row r : monthly) {
                String key = r.label(Dim.SUPER_CHANNEL);
                point.merge(key, r.monthSales(m), (a, b) -> (Double) a + (Double) b);
                if (r.id(Dim.CORPORATION) == client) point.merge(key + " (client)", r.monthSales(m), (a, b) -> (Double) a + (Double) b);
            }
            series.add(point);
        }
        out.put("monthlyBySuperChannel", series);
        List<Row> annual = cube.annual(f, Dim.SUPER_CHANNEL);
        List<Map<String, Object>> trend = new ArrayList<>();
        for (int y : years()) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("period", periodName(y));
            for (Row r : annual) point.put(r.label(Dim.SUPER_CHANNEL), r.sales(y));
            trend.add(point);
        }
        out.put("annualBySuperChannel", trend);
        return out;
    }

    // ------------------------------------------------------------------ lookups

    public Map<String, Object> filterOptions() {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Long> scope = cube.effectiveFamilies(null);
        String famSql = "SELECT id, name FROM md_product_family WHERE is_deleted = FALSE"
                + (scope == null ? "" : " AND id IN (:ids)") + " ORDER BY name";
        out.put("families", jdbc.queryForList(famSql, Map.of("ids", scope == null || scope.isEmpty() ? List.of(-1L) : scope)));
        out.put("channels", jdbc.queryForList("""
                SELECT c.id, c.name, s.name AS "superChannel", c.super_channel_id AS "superChannelId"
                FROM lkp_channel c JOIN lkp_super_channel s ON s.id = c.super_channel_id WHERE c.is_deleted = FALSE ORDER BY s.name, c.name""", Map.of()));
        out.put("superChannels", jdbc.queryForList("SELECT id, name FROM lkp_super_channel WHERE is_deleted = FALSE ORDER BY name", Map.of()));
        out.put("forms", jdbc.queryForList("SELECT id, name FROM lkp_dosage_form WHERE is_deleted = FALSE ORDER BY name", Map.of()));
        out.put("corporations", jdbc.queryForList("SELECT id, name, is_client AS client FROM md_corporation WHERE is_deleted = FALSE ORDER BY name", Map.of()));
        out.put("molecules", jdbc.queryForList("SELECT id, name FROM md_molecule WHERE is_deleted = FALSE ORDER BY name", Map.of()));
        out.put("marketTypes", List.of("BRAND", "GENERIC", "BRANDED GENERIC"));
        Long b = batch.currentOrNull();
        out.put("years", b == null ? List.of() : batch.years(b));
        out.put("months", b == null ? List.of() : batch.months(b).stream().map(LocalDate::toString).toList());
        out.put("clientCorporationId", batch.clientCorporationId());
        out.put("clientName", clientName());
        out.put("currentBatchId", b);
        if (b != null) {
            out.put("dataset", jdbc.queryForMap("""
                    SELECT id, file_name AS "fileName", period_label AS "periodLabel", loaded_rows AS "rows", dq_score AS "dqScore",
                           published_at AS "publishedAt", approved_by_name AS "approvedBy" FROM imp_batch WHERE id = :id""", Map.of("id", b)));
        }
        return out;
    }
}
