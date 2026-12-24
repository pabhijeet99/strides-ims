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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * Competitive intelligence for the Competitor tab: Strides versus its competitors, overall and per molecule
 * (product family). Everything is calculated here from the published dataset with fixed formulas and the
 * thresholds in {@link CompetitiveRules}. Nothing is sent to an AI model or any external service.
 *
 * <p>Basis: VALUE = sales in US$, VOLUME = units. Market share, growth and ranks are computed on the chosen basis.
 */
@Service
@RequiredArgsConstructor
public class CompetitiveService {

    private final MarketCube cube;
    private final AnalyticsService analytics;
    private final CompetitiveRules rules;
    private final NamedParameterJdbcTemplate jdbc;

    public enum Basis {
        VALUE, VOLUME;

        public static Basis of(String s) {
            return s != null && s.equalsIgnoreCase("volume") ? VOLUME : VALUE;
        }

        double of(MarketCube.Measures m) {
            return m == null ? 0 : this == VOLUME ? m.units : m.sales;
        }

        double of(Row r, int year) {
            return this == VOLUME ? r.units(year) : r.sales(year);
        }
    }

    /** One company in one market (overall or a molecule) for the selected year versus the previous year. */
    public record CompanyStat(Long id, String name, boolean client, double current, double previous, Double growthPct,
                              Double sharePct, Double sharePrevPct, Double shareChangePp, Integer rank, Integer prevRank,
                              double sales, double salesPrev, double units, double unitsPrev) {
    }

    /** A rule-based business observation. tone = positive | negative | neutral. */
    public record Observation(String tone, String text, String rule) {
    }

    /** A rule-based opportunity or risk. kind = OPPORTUNITY | RISK; impact = market size on the chosen basis. */
    public record Signal(String kind, String title, String detail, String rule, Long familyId, String family, double impact) {
    }

    /** Market totals plus companies ranked by the current year (then the previous year). */
    record MarketStats(double total, double totalPrev, List<CompanyStat> companies, CompanyStat client) {
        Double growthPct() {
            return AnalyticsService.pct(total, totalPrev);
        }

        CompanyStat leader() {
            return companies.isEmpty() || companies.get(0).current() <= 0 ? null : companies.get(0);
        }

        CompanyStat byRank(Integer rank) {
            if (rank == null) return null;
            return companies.stream().filter(c -> Objects.equals(c.rank(), rank)).findFirst().orElse(null);
        }

        List<CompanyStat> competitors() {
            return companies.stream().filter(c -> !c.client()).toList();
        }
    }

    // ------------------------------------------------------------------ overview (Competitor tab)

    public Map<String, Object> overview(MarketFilter f, Basis b) {
        int y = analytics.year(f);
        int py = y - 1;
        long client = analytics.clientId();
        String cur = analytics.periodName(y);
        String prev = analytics.periodName(py);

        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        // Overall market = all tracked molecules in the filter, aggregated by company.
        MarketStats overall = stats(aggregateByCorporation(famCorp), y, b, client);

        Map<Long, List<Row>> byFamily = famCorp.stream()
                .collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY), LinkedHashMap::new, Collectors.toList()));
        Map<Long, String> molecules = moleculeNames();

        // Opportunity score: the shared method on the portfolio rows (always by value), so it matches every other page.
        Map<Long, Double> scores = new HashMap<>();
        for (AnalyticsService.FamilyRow r : analytics.portfolio(f)) scores.put(r.id(), r.opportunityScore());
        List<Map<String, Object>> moleculeRows = new ArrayList<>();
        List<Signal> signals = new ArrayList<>();
        Set<Long> clientFamilies = new HashSet<>();
        int led = 0, gaining = 0, losing = 0, present = 0, outgrowing = 0;
        int[] buckets = new int[4];
        int[] bucketsPrev = new int[4];
        // competitor -> [value in Strides molecules, previous value, molecules where ahead of Strides]
        Map<Long, double[]> inClientMolecules = new HashMap<>();
        Map<Long, String> corpNames = new HashMap<>();
        double clientMarketsTotal = 0, clientMarketsTotalPrev = 0;

        for (Map.Entry<Long, List<Row>> e : byFamily.entrySet()) {
            long famId = e.getKey();
            String famName = e.getValue().get(0).label(Dim.FAMILY);
            MarketStats s = stats(e.getValue(), y, b, client);
            if (s.total() == 0 && s.totalPrev() == 0) continue;
            CompanyStat c = s.client();
            boolean isPresent = c != null && c.current() > 0;
            if (isPresent) {
                present++;
                clientFamilies.add(famId);
                if (Objects.equals(c.rank(), 1)) led++;
                if (c.shareChangePp() != null && c.shareChangePp() >= rules.shareChangePp()) gaining++;
                if (c.shareChangePp() != null && c.shareChangePp() <= -rules.shareChangePp()) losing++;
                if (c.growthPct() != null && s.growthPct() != null && c.growthPct() > s.growthPct()) outgrowing++;
                clientMarketsTotal += s.total();
                clientMarketsTotalPrev += s.totalPrev();
                for (CompanyStat k : s.competitors()) {
                    corpNames.put(k.id(), k.name());
                    double[] a = inClientMolecules.computeIfAbsent(k.id(), x -> new double[3]);
                    a[0] += k.current();
                    a[1] += k.previous();
                    if (k.rank() != null && k.rank() < c.rank()) a[2]++;
                }
            }
            if (isPresent && c.rank() != null) buckets[Math.min(c.rank(), 4) - 1]++;
            if (c != null && c.prevRank() != null) bucketsPrev[Math.min(c.prevRank(), 4) - 1]++;
            CompanyStat closest = closestCompetitor(s);
            CompanyStat leader = s.leader();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", famId);
            m.put("name", famName);
            m.put("molecule", molecules.get(famId));
            m.put("market", s.total());
            m.put("marketPrev", s.totalPrev());
            m.put("marketGrowthPct", s.growthPct());
            m.put("client", c == null ? 0 : c.current());
            m.put("clientPrev", c == null ? 0 : c.previous());
            m.put("clientGrowthPct", c == null ? null : c.growthPct());
            m.put("sharePct", c == null ? null : c.sharePct());
            m.put("shareChangePp", c == null ? null : c.shareChangePp());
            m.put("rank", c == null ? null : c.rank());
            m.put("prevRank", c == null ? null : c.prevRank());
            m.put("competitors", (int) s.companies().stream().filter(k -> k.current() > 0 && !k.client()).count());
            m.put("leader", leader == null ? null : leader.name());
            m.put("leaderSharePct", leader == null ? null : leader.sharePct());
            m.put("closest", closest == null ? null : closest.name());
            m.put("closestId", closest == null ? null : closest.id());
            m.put("gapPp", gap(c, closest));
            m.put("status", status(c));
            m.put("opportunityScore", scores.get(famId));
            List<Signal> fs = signals(s, famId, famName, b, cur, prev);
            m.put("opportunities", fs.stream().filter(x -> x.kind().equals("OPPORTUNITY")).count());
            m.put("risks", fs.stream().filter(x -> x.kind().equals("RISK")).count());
            // Portfolio view: competitor-driven signals only matter where Strides actually sells.
            signals.addAll(isPresent ? fs : fs.stream().filter(x -> !isCompetitorSignal(x)).toList());
            moleculeRows.add(m);
        }
        moleculeRows.sort(Comparator.comparingDouble((Map<String, Object> m) -> (double) m.get("market")).reversed());

        // Strongest competitors = biggest players inside the molecules where Strides sells.
        List<Map<String, Object>> strongest = new ArrayList<>();
        for (Map.Entry<Long, double[]> e : inClientMolecules.entrySet()) {
            double[] a = e.getValue();
            if (a[0] <= 0) continue;
            CompanyStat o = overall.companies().stream().filter(k -> k.id().equals(e.getKey())).findFirst().orElse(null);
            Double sh = AnalyticsService.share(a[0], clientMarketsTotal);
            Double shp = AnalyticsService.share(a[1], clientMarketsTotalPrev);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getKey());
            m.put("name", corpNames.get(e.getKey()));
            m.put("inClientMolecules", a[0]);
            m.put("inClientMoleculesPrev", a[1]);
            m.put("sharePct", sh);
            m.put("shareChangePp", sh == null || shp == null ? null : sh - shp);
            m.put("growthPct", AnalyticsService.pct(a[0], a[1]));
            m.put("aheadIn", (int) a[2]);
            m.put("overallRank", o == null ? null : o.rank());
            strongest.add(m);
        }
        strongest.sort(Comparator.comparingDouble((Map<String, Object> m) -> (double) m.get("inClientMolecules")).reversed());
        if (strongest.size() > 12) strongest = new ArrayList<>(strongest.subList(0, 12));

        CompanyStat c = overall.client();
        List<CompanyStat> movers = overall.competitors().stream()
                .filter(k -> k.shareChangePp() != null && k.sharePct() != null && (k.current() > 0 || k.previous() > 0))
                .toList();
        List<CompanyStat> gainers = movers.stream().filter(k -> k.shareChangePp() > 0)
                .sorted(Comparator.comparingDouble(CompanyStat::shareChangePp).reversed()).limit(6).toList();
        List<CompanyStat> losers = movers.stream().filter(k -> k.shareChangePp() < 0)
                .sorted(Comparator.comparingDouble(CompanyStat::shareChangePp)).limit(6).toList();
        List<CompanyStat> faster = c == null || c.growthPct() == null ? List.of() : overall.competitors().stream()
                .filter(k -> k.rank() != null && k.rank() <= 20 && k.growthPct() != null
                        && k.growthPct() > c.growthPct() + rules.fasterGrowthPp())
                .sorted(Comparator.comparingDouble(CompanyStat::current).reversed()).toList();

        Map<String, Object> position = new LinkedHashMap<>();
        position.put("rank", c == null ? null : c.rank());
        position.put("prevRank", c == null ? null : c.prevRank());
        position.put("sharePct", c == null ? null : c.sharePct());
        position.put("sharePrevPct", c == null ? null : c.sharePrevPct());
        position.put("shareChangePp", c == null ? null : c.shareChangePp());
        position.put("current", c == null ? 0 : c.current());
        position.put("previous", c == null ? 0 : c.previous());
        position.put("growthPct", c == null ? null : c.growthPct());
        position.put("marketGrowthPct", overall.growthPct());
        position.put("market", overall.total());
        position.put("companies", (int) overall.companies().stream().filter(k -> k.current() > 0).count());
        position.put("leader", overall.leader() == null ? null : overall.leader().name());
        position.put("moleculesTracked", moleculeRows.size());
        position.put("moleculesPresent", present);
        position.put("moleculesLed", led);
        position.put("moleculesGaining", gaining);
        position.put("moleculesLosing", losing);
        position.put("moleculesOutgrowing", outgrowing);
        List<Map<String, Object>> rankMix = new ArrayList<>();
        String[] labels = {"Rank 1", "Rank 2", "Rank 3", "Rank 4 and below"};
        for (int i = 0; i < 4; i++) rankMix.add(Map.of("label", labels[i], "current", buckets[i], "previous", bucketsPrev[i]));
        position.put("rankMix", rankMix);

        List<Observation> insights = new ArrayList<>(observe(overall, b, cur, prev, "across the tracked market"));
        if (present > 0) {
            insights.add(new Observation(gaining >= losing ? "positive" : "negative",
                    String.format(Locale.ROOT, "Strides gained share in %d and lost share in %d of the %d molecules where it sells (%s versus %s).",
                            gaining, losing, present, cur, prev),
                    "Share change of at least ±" + num(rules.shareChangePp()) + " pp per molecule"));
            insights.add(new Observation(led > 0 ? "positive" : "neutral",
                    String.format(Locale.ROOT, "Strides is the market leader in %d of %d molecules and outgrows the market in %d.", led, present, outgrowing),
                    "Rank #1 by " + basisWord(b) + "; Strides growth above market growth"));
        }

        boolean comparable = comparable(py);
        insights = levelOnly(insights, comparable);
        List<Signal> opps = top(levelOnlySignals(signals, comparable), "OPPORTUNITY", 12);
        List<Signal> risks = top(levelOnlySignals(signals, comparable), "RISK", 12);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("basis", b.name());
        out.put("year", y);
        out.put("previousYear", py);
        out.put("periodLabel", analytics.periodName(y));
        out.put("previousLabel", analytics.periodName(py));
        out.put("position", position);
        out.put("insights", insights);
        out.put("opportunities", opps);
        out.put("risks", risks);
        out.put("molecules", moleculeRows);
        out.put("strongest", strongest);
        out.put("gainers", gainers);
        out.put("losers", losers);
        out.put("fasterThanStrides", faster.stream().limit(8).toList());
        out.put("rules", rules);
        return out;
    }

    // ------------------------------------------------------------------ molecule dashboard

    public Map<String, Object> molecule(long familyId, MarketFilter f, Basis b) {
        if (cube.effectiveFamilies(List.of(familyId)).isEmpty()) {
            throw new ResourceNotFoundException("Product family", "id", familyId);
        }
        MarketFilter ff = f.withFamilies(List.of(familyId));
        int y = analytics.year(f);
        int py = y - 1;
        long client = analytics.clientId();
        String cur = analytics.periodName(y);
        String prev = analytics.periodName(py);

        List<Row> rows = cube.annual(ff, Dim.CORPORATION);
        Map<String, Object> family = jdbc.queryForList(
                "SELECT pf.id, pf.name, m.name AS molecule FROM md_product_family pf LEFT JOIN md_molecule m ON m.id = pf.molecule_id WHERE pf.id = :id",
                Map.of("id", familyId)).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Product family", "id", familyId));
        MarketStats s = stats(rows, y, b, client);
        CompanyStat c = s.client();
        CompanyStat closest = closestCompetitor(s);

        Map<String, Object> kpis = new LinkedHashMap<>();
        kpis.put("sharePct", c == null ? null : c.sharePct());
        kpis.put("sharePrevPct", c == null ? null : c.sharePrevPct());
        kpis.put("shareChangePp", c == null ? null : c.shareChangePp());
        kpis.put("current", c == null ? 0 : c.current());
        kpis.put("previous", c == null ? 0 : c.previous());
        kpis.put("sales", c == null ? 0 : c.sales());
        kpis.put("salesPrev", c == null ? 0 : c.salesPrev());
        kpis.put("units", c == null ? 0 : c.units());
        kpis.put("unitsPrev", c == null ? 0 : c.unitsPrev());
        kpis.put("growthPct", c == null ? null : c.growthPct());
        kpis.put("market", s.total());
        kpis.put("marketPrev", s.totalPrev());
        kpis.put("marketGrowthPct", s.growthPct());
        kpis.put("rank", c == null ? null : c.rank());
        kpis.put("prevRank", c == null ? null : c.prevRank());
        kpis.put("companies", (int) s.companies().stream().filter(k -> k.current() > 0).count());
        kpis.put("closest", closest);
        kpis.put("closestAhead", closest != null && (c == null || c.rank() == null
                || (closest.rank() != null && closest.rank() < c.rank())));
        kpis.put("gapPp", gap(c, closest));
        kpis.put("gapPrevPp", c == null || closest == null || c.sharePrevPct() == null || closest.sharePrevPct() == null
                ? null : c.sharePrevPct() - closest.sharePrevPct());

        List<Map<String, Object>> series = chartSeries(s);
        Map<Long, String> keyOf = new HashMap<>();
        for (Map<String, Object> se : series) if (se.get("id") != null) keyOf.put((Long) se.get("id"), (String) se.get("key"));

        // All companies, last 4 MAT years up to the selected year.
        List<Integer> years = analytics.years().stream().filter(yy -> yy <= y).toList();
        years = years.subList(Math.max(0, years.size() - 4), years.size());
        List<Map<String, Object>> annualPoints = new ArrayList<>();
        for (int yy : years) {
            final int year = yy;
            annualPoints.add(point(analytics.periodName(yy), rows, keyOf, r -> b.of(r, year), r -> r.sales(year), r -> r.units(year), null));
        }
        // Ranks per year for the trend tooltip.
        for (int i = 0; i < years.size(); i++) addRanks(annualPoints.get(i), rows, keyOf, b, years.get(i));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("family", family);
        out.put("basis", b.name());
        out.put("year", y);
        out.put("previousYear", py);
        out.put("periodLabel", analytics.periodName(y));
        out.put("previousLabel", analytics.periodName(py));
        out.put("kpis", kpis);
        out.put("series", series);
        out.put("annual", annualPoints);
        out.put("monthly", monthly(ff, y, b, client, keyOf));
        out.put("companies", s.companies().stream().filter(k -> k.current() > 0 || k.previous() > 0).toList());
        out.put("insights", levelOnly(observe(s, b, cur, prev, "in this molecule"), comparable(py)));
        out.put("signals", levelOnlySignals(signals(s, familyId, (String) family.get("name"), b, cur, prev), comparable(py)));
        out.put("rules", rules);
        return out;
    }

    private Map<String, Object> monthly(MarketFilter ff, int y, Basis b, long client, Map<Long, String> keyOf) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<LocalDate> window = monthWindow(y);
        if (window.size() < 2) {
            out.put("available", false);
            out.put("message", monthsUnavailable(y));
            return out;
        }
        List<Row> rows = cube.monthly(ff, Dim.CORPORATION);
        List<Map<String, Object>> points = new ArrayList<>();
        Map<String, Object> prevPoint = null;
        for (LocalDate m : window) {
            Map<String, Object> p = point(m.toString().substring(0, 7), rows, keyOf,
                    r -> b.of(r.months.get(m)), r -> r.monthSales(m), r -> r.months.get(m) == null ? 0 : r.months.get(m).units, prevPoint);
            // Monthly ranks across all companies.
            List<Row> ranked = rows.stream().filter(r -> b.of(r.months.get(m)) > 0)
                    .sorted(Comparator.comparingDouble((Row r) -> b.of(r.months.get(m))).reversed()).toList();
            for (int i = 0; i < ranked.size(); i++) {
                String k = keyOf.get(ranked.get(i).id(Dim.CORPORATION));
                if (k != null) p.put(k + "_rank", i + 1);
            }
            points.add(p);
            prevPoint = p;
        }
        double sum = points.stream().mapToDouble(p -> (double) p.get("total")).sum();
        if (sum == 0) {
            out.put("available", false);
            out.put("message", "No monthly sales were recorded for this molecule in the last 6 months.");
            return out;
        }
        out.put("available", true);
        out.put("points", points);
        out.put("from", window.get(0).toString().substring(0, 7));
        out.put("to", window.get(window.size() - 1).toString().substring(0, 7));
        return out;
    }

    /** The last 6 months inside MAT year y (MAT years end with the dataset's last month). */
    private List<LocalDate> monthWindow(int y) {
        List<LocalDate> all = analytics.months();
        if (all.isEmpty()) return List.of();
        int latestYear = analytics.years().get(analytics.years().size() - 1);
        LocalDate end = all.get(all.size() - 1).minusYears(latestYear - y);
        LocalDate start = end.minusMonths(12);
        List<LocalDate> window = all.stream().filter(m -> !m.isAfter(end) && m.isAfter(start)).toList();
        return window.subList(Math.max(0, window.size() - 6), window.size());
    }

    private String monthsUnavailable(int y) {
        List<LocalDate> all = analytics.months();
        if (all.isEmpty()) return "This dataset has no monthly values.";
        return String.format(Locale.ROOT,
                "Monthly values in this dataset cover %s to %s only, so the last 6 months of MAT %d are not available.",
                all.get(0).toString().substring(0, 7), all.get(all.size() - 1).toString().substring(0, 7), y);
    }

    /** One chart point: per series key the value on the basis, its share, US$ sales, units and change versus prevPoint. */
    private Map<String, Object> point(String period, List<Row> rows, Map<Long, String> keyOf, ToDoubleFunction<Row> value,
                                      ToDoubleFunction<Row> sales, ToDoubleFunction<Row> units, Map<String, Object> prevPoint) {
        Map<String, Double> v = new LinkedHashMap<>();
        Map<String, Double> sv = new HashMap<>();
        Map<String, Double> uv = new HashMap<>();
        double total = 0;
        for (Row r : rows) {
            String k = keyOf.getOrDefault(r.id(Dim.CORPORATION), "others");
            double x = value.applyAsDouble(r);
            total += x;
            v.merge(k, x, Double::sum);
            sv.merge(k, sales.applyAsDouble(r), Double::sum);
            uv.merge(k, units.applyAsDouble(r), Double::sum);
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("period", period);
        p.put("total", total);
        for (Map.Entry<String, Double> e : v.entrySet()) {
            String k = e.getKey();
            p.put(k, e.getValue());
            p.put(k + "_share", AnalyticsService.share(e.getValue(), total));
            p.put(k + "_sales", sv.get(k));
            p.put(k + "_units", uv.get(k));
            if (prevPoint != null && prevPoint.get(k) instanceof Double pv) p.put(k + "_chg", AnalyticsService.pct(e.getValue(), pv));
        }
        return p;
    }

    private void addRanks(Map<String, Object> p, List<Row> rows, Map<Long, String> keyOf, Basis b, int year) {
        List<Row> ranked = rows.stream().filter(r -> b.of(r, year) > 0)
                .sorted(Comparator.comparingDouble((Row r) -> b.of(r, year)).reversed()).toList();
        for (int i = 0; i < ranked.size(); i++) {
            String k = keyOf.get(ranked.get(i).id(Dim.CORPORATION));
            if (k != null) p.put(k + "_rank", i + 1);
        }
    }

    /**
     * Companies drawn individually: Strides first (bottom of each stack), then the largest competitors by the
     * selected year, then "All others". The order and keys are fixed for every period so colours and stacking
     * stay consistent across years and months.
     */
    private List<Map<String, Object>> chartSeries(MarketStats s) {
        int n = rules.chartCompanies();
        List<CompanyStat> list = new ArrayList<>();
        if (s.client() != null) list.add(s.client());
        s.competitors().stream().limit(Math.max(1, n - list.size())).forEach(list::add);
        boolean others = s.companies().size() > list.size();
        List<Map<String, Object>> out = new ArrayList<>();
        for (CompanyStat k : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", "c" + k.id());
            m.put("id", k.id());
            m.put("name", k.name());
            m.put("client", k.client());
            out.add(m);
        }
        if (others) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", "others");
            m.put("id", null);
            m.put("name", "All others (" + (s.companies().size() - list.size()) + ")");
            m.put("client", false);
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------ Strides versus one competitor

    /**
     * Strides against one competitor across the tracked market: totals, last 4 MAT years, last 6 months,
     * molecule-by-molecule comparison and rule-based observations, opportunities and risks. Strides is always the
     * primary company. Returns {self: true} when the id is Strides itself.
     */
    public Map<String, Object> headToHead(long corpId, MarketFilter f, Basis b) {
        long client = analytics.clientId();
        Map<String, Object> out = new LinkedHashMap<>();
        if (corpId == client) {
            out.put("self", true);
            return out;
        }
        String compName = jdbc.queryForList("SELECT name FROM md_corporation WHERE id = :id", Map.of("id", corpId), String.class)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Corporation", "id", corpId));
        int y = analytics.year(f);
        int py = y - 1;
        String cur = analytics.periodName(y);
        String prev = analytics.periodName(py);

        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        MarketStats all = stats(famCorp, y, b, client);
        CompanyStat s = all.client();
        CompanyStat k = find(all, corpId);
        String sName = s != null ? s.name() : "Strides";

        // Last 4 MAT years up to the selected year.
        List<Integer> years = analytics.years().stream().filter(yy -> yy <= y).toList();
        years = years.subList(Math.max(0, years.size() - 4), years.size());
        List<Map<String, Object>> annual = new ArrayList<>();
        Map<String, Object> prevPoint = null;
        for (int yy : years) {
            Map<Long, Double> byCorp = new HashMap<>();
            for (Row r : famCorp) byCorp.merge(r.id(Dim.CORPORATION), b.of(r, yy), Double::sum);
            Map<String, Object> p = pairPoint(analytics.periodName(yy), byCorp, client, corpId, prevPoint);
            annual.add(p);
            prevPoint = p;
        }

        // Last 6 months inside the selected MAT year, where monthly values exist.
        Map<String, Object> monthly = new LinkedHashMap<>();
        List<LocalDate> window = monthWindow(y);
        if (window.size() < 2) {
            monthly.put("available", false);
            monthly.put("message", monthsUnavailable(y));
        } else {
            List<Row> mrows = cube.monthly(f, Dim.CORPORATION);
            List<Map<String, Object>> points = new ArrayList<>();
            Map<String, Object> pm = null;
            for (LocalDate m : window) {
                Map<Long, Double> byCorp = new HashMap<>();
                for (Row r : mrows) byCorp.merge(r.id(Dim.CORPORATION), b.of(r.months.get(m)), Double::sum);
                Map<String, Object> p = pairPoint(m.toString().substring(0, 7), byCorp, client, corpId, pm);
                points.add(p);
                pm = p;
            }
            double both = points.stream().mapToDouble(p -> (double) p.get("s") + (double) p.get("c")).sum();
            if (both == 0) {
                monthly.put("available", false);
                monthly.put("message", "Neither Strides nor " + compName + " recorded monthly sales in the last 6 months of this selection.");
            } else {
                monthly.put("available", true);
                monthly.put("points", points);
                monthly.put("from", window.get(0).toString().substring(0, 7));
                monthly.put("to", window.get(window.size() - 1).toString().substring(0, 7));
            }
        }

        // Molecule by molecule.
        Map<Long, List<Row>> byFamily = famCorp.stream()
                .collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY), LinkedHashMap::new, Collectors.toList()));
        Map<Long, String> molNames = moleculeNames();
        List<Map<String, Object>> mols = new ArrayList<>();
        int common = 0, sLeads = 0, cLeads = 0, sOnly = 0, cOnly = 0, commonShrinking = 0;
        List<Signal> molOpp = new ArrayList<>();
        List<Signal> molRisk = new ArrayList<>();
        for (Map.Entry<Long, List<Row>> e : byFamily.entrySet()) {
            long famId = e.getKey();
            String fam = e.getValue().get(0).label(Dim.FAMILY);
            MarketStats ms = stats(e.getValue(), y, b, client);
            CompanyStat a = ms.client();
            CompanyStat c = find(ms, corpId);
            boolean aIn = a != null && a.current() > 0;
            boolean cIn = c != null && c.current() > 0;
            if (!aIn && !cIn) continue;
            String presence = aIn && cIn ? "BOTH" : aIn ? "STRIDES_ONLY" : "COMPETITOR_ONLY";
            double aSh = shareOf(a, false), aShP = shareOf(a, true), cSh = shareOf(c, false), cShP = shareOf(c, true);
            double gap = aSh - cSh;
            double gapPrev = aShP - cShP;
            boolean wasCompeting = a != null && c != null && a.previous() > 0 && c.previous() > 0;
            String leads = aIn && (!cIn || a.current() >= c.current()) ? "STRIDES" : "COMPETITOR";
            Double mg = ms.growthPct();
            switch (presence) {
                case "BOTH" -> {
                    common++;
                    if (leads.equals("STRIDES")) sLeads++; else cLeads++;
                    if (mg != null && mg < 0) commonShrinking++;
                }
                case "STRIDES_ONLY" -> sOnly++;
                default -> cOnly++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", famId);
            m.put("name", fam);
            m.put("molecule", molNames.get(famId));
            m.put("market", ms.total());
            m.put("marketGrowthPct", mg);
            m.put("presence", presence);
            m.put("leads", leads);
            m.put("leader", ms.leader() == null ? null : ms.leader().name());
            m.put("sCurrent", a == null ? 0 : a.current());
            m.put("sShare", aIn ? aSh : null);
            m.put("sShareChg", a == null ? null : a.shareChangePp());
            m.put("sGrowth", a == null ? null : a.growthPct());
            m.put("sRank", a == null ? null : a.rank());
            m.put("cCurrent", c == null ? 0 : c.current());
            m.put("cShare", cIn ? cSh : null);
            m.put("cShareChg", c == null ? null : c.shareChangePp());
            m.put("cGrowth", c == null ? null : c.growthPct());
            m.put("cRank", c == null ? null : c.rank());
            m.put("gapPp", gap);
            m.put("gapChangePp", wasCompeting ? gap - gapPrev : null);
            mols.add(m);

            double impact = ms.total();
            String mkt = amount(ms.total(), b);
            // Opportunities
            if (cIn && c.shareChangePp() != null && c.shareChangePp() <= -rules.weakeningPp() && cShP >= rules.minRelevantSharePct()) {
                molOpp.add(new Signal("OPPORTUNITY", compName + " is losing share in " + fam,
                        String.format(Locale.ROOT, "%s share fell %s to %s (from %s). Strides holds %s.", compName,
                                pp(-c.shareChangePp()), sh(cSh), sh(cShP), aIn ? sh(aSh) : "no share"),
                        "Competitor share down by at least " + num(rules.weakeningPp()) + " pp", famId, fam, impact));
            }
            if ("BOTH".equals(presence) && leads.equals("COMPETITOR") && -gap <= rules.overtakeGapPp()) {
                molOpp.add(new Signal("OPPORTUNITY", "Within reach of overtaking " + compName + " in " + fam,
                        String.format(Locale.ROOT, "Strides is %s behind (%s vs %s)%s.", pp(-gap), sh(aSh), sh(cSh),
                                wasCompeting && gap - gapPrev > 0 ? ", and the gap narrowed by " + pp(gap - gapPrev) + " this year" : ""),
                        "Competitor ahead by no more than " + num(rules.overtakeGapPp()) + " pp", famId, fam, impact));
            }
            if (aIn && cIn && mg != null && mg >= rules.growingMarketPct() && aSh < rules.lowSharePct()) {
                molOpp.add(new Signal("OPPORTUNITY", "Growing market, low Strides share: " + fam,
                        String.format(Locale.ROOT, "Market %s (%s). Strides holds %s, %s %s.", mkt, signedPct(mg), sh(aSh), compName, sh(cSh)),
                        "Market growth at least " + num(rules.growingMarketPct()) + "% and Strides share below " + num(rules.lowSharePct()) + "%",
                        famId, fam, impact));
            }
            if ("COMPETITOR_ONLY".equals(presence)) {
                molOpp.add(new Signal("OPPORTUNITY", compName + " sells " + fam + ", Strides does not",
                        String.format(Locale.ROOT, "Market %s (%s); %s holds %s (#%d). Subject to a commercial feasibility review.",
                                mkt, signedPct(mg), compName, sh(cSh), c.rank()),
                        "Competitor present, Strides absent", famId, fam, impact));
            }
            // Risks
            if ("BOTH".equals(presence) && a.shareChangePp() != null && a.shareChangePp() <= -rules.shareChangePp()) {
                molRisk.add(new Signal("RISK", "Strides is losing share in " + fam,
                        String.format(Locale.ROOT, "Strides share fell %s to %s; %s moved %s to %s.", pp(-a.shareChangePp()), sh(aSh),
                                compName, signedPp(c.shareChangePp()), sh(cSh)),
                        "Strides share down by at least " + num(rules.shareChangePp()) + " pp", famId, fam, impact));
            }
            if (wasCompeting && aIn && cIn && gapPrev > 0 && gapPrev - gap >= rules.shareChangePp()) {
                molRisk.add(new Signal("RISK", gap > 0 ? compName + " is closing the gap in " + fam : compName + " overtook Strides in " + fam,
                        gap > 0
                                ? String.format(Locale.ROOT, "Strides' lead narrowed from %s to %s (%s vs %s).", pp(gapPrev), pp(gap), sh(aSh), sh(cSh))
                                : String.format(Locale.ROOT, "Strides was %s ahead in %s and is now %s behind (%s vs %s).", pp(gapPrev), prev, pp(-gap), sh(aSh), sh(cSh)),
                        "Strides' share lead reduced by at least " + num(rules.shareChangePp()) + " pp", famId, fam, impact));
            }
            if ("BOTH".equals(presence) && c.growthPct() != null && cSh >= rules.minRelevantSharePct()
                    && (a.growthPct() == null || c.growthPct() > a.growthPct() + rules.fasterGrowthPp())) {
                molRisk.add(new Signal("RISK", compName + " is growing faster in " + fam,
                        String.format(Locale.ROOT, "%s %s versus Strides %s; %s now holds %s.", compName, signedPct(c.growthPct()),
                                a.growthPct() == null ? "(new)" : signedPct(a.growthPct()), compName, sh(cSh)),
                        "Competitor growth exceeds Strides' by at least " + num(rules.fasterGrowthPp()) + " points", famId, fam, impact));
            }
            if ("BOTH".equals(presence) && a.growthPct() != null && a.growthPct() < 0 && mg != null && mg >= rules.growingMarketPct()) {
                molRisk.add(new Signal("RISK", "Strides sales declining in a growing market: " + fam,
                        String.format(Locale.ROOT, "Strides %s while the market grew %s.", signedPct(a.growthPct()), signedPct(mg)),
                        "Strides growth below 0% while the market grows at least " + num(rules.growingMarketPct()) + "%", famId, fam, impact));
            }
        }
        mols.sort(Comparator.comparingDouble((Map<String, Object> m) -> (double) m.get("market")).reversed());

        // Overall observations.
        List<Observation> obs = new ArrayList<>();
        Double sg = s == null ? null : s.growthPct();
        Double cg = k == null ? null : k.growthPct();
        if (sg != null && cg != null) {
            if (sg >= cg) obs.add(new Observation("positive", String.format(Locale.ROOT,
                    "Strides is outperforming %s: %s growth versus %s.", compName, signedPct(sg), signedPct(cg)), "Strides growth ≥ competitor growth"));
            else obs.add(new Observation("negative", String.format(Locale.ROOT,
                    "%s is growing faster than Strides: %s versus %s.", compName, signedPct(cg), signedPct(sg)), "Competitor growth > Strides growth"));
        }
        double sSh = shareOf(s, false), sShP = shareOf(s, true), kSh = shareOf(k, false), kShP = shareOf(k, true);
        if (s != null && s.shareChangePp() != null) {
            double d = s.shareChangePp();
            String tone = d >= rules.shareChangePp() ? "positive" : d <= -rules.shareChangePp() ? "negative" : "neutral";
            String verb = d >= rules.shareChangePp() ? "is gaining market share" : d <= -rules.shareChangePp() ? "is losing market share" : "held its market share";
            obs.add(new Observation(tone, String.format(Locale.ROOT, "Strides %s: %s → %s (%s); %s moved %s to %s.", verb, sh(sShP), sh(sSh),
                    signedPp(d), compName, k == null ? "–" : signedPp(k.shareChangePp()), sh(kSh)), "Share change of at least ±" + num(rules.shareChangePp()) + " pp"));
        }
        double gapAll = sSh - kSh, gapAllPrev = sShP - kShP;
        if (gapAll > 0 && gapAllPrev > 0) obs.add(new Observation("positive", String.format(Locale.ROOT,
                "Strides maintains its lead over %s: %s ahead (was %s).", compName, pp(gapAll), pp(gapAllPrev)), "Strides ahead in both years"));
        else if (gapAll > 0) obs.add(new Observation("positive", String.format(Locale.ROOT,
                "Strides overtook %s and is now %s ahead.", compName, pp(gapAll)), "Strides behind last year, ahead this year"));
        else if (gapAllPrev > 0) obs.add(new Observation("negative", String.format(Locale.ROOT,
                "%s overtook Strides and is now %s ahead.", compName, pp(-gapAll)), "Strides ahead last year, behind this year"));
        else obs.add(new Observation(gapAll >= gapAllPrev ? "neutral" : "negative", String.format(Locale.ROOT,
                "%s is %s ahead of Strides (was %s).", compName, pp(-gapAll), pp(-gapAllPrev)), "Competitor ahead in both years"));
        if (s != null && Objects.equals(s.rank(), 1)) obs.add(new Observation("positive", String.format(Locale.ROOT,
                "Strides is the market leader across the selected molecules with %s share%s.", sh(sSh),
                Objects.equals(s.prevRank(), 1) ? " and kept the #1 position" : ""), "Strides rank #1"));
        if (k == null || k.current() <= 0) {
            obs.add(new Observation("neutral", String.format(Locale.ROOT, "%s has no sales in the selected molecules in %s%s.", compName, cur,
                    k != null && k.previous() > 0 ? " (it sold " + amount(k.previous(), b) + " in " + prev + ")" : ""), "Competitor sales = 0"));
        }
        if (common > 0 || cOnly > 0) {
            obs.add(new Observation(sLeads >= cLeads ? "positive" : "negative", String.format(Locale.ROOT,
                    "Both companies sell %d common %s: Strides leads in %d, %s in %d. %s sells %d %s Strides does not; Strides sells %d that %s does not.",
                    common, plural(common, "molecule"), sLeads, compName, cLeads, compName, cOnly, plural(cOnly, "molecule"), sOnly, compName),
                    "Count of molecules by who sells more"));
        }
        Double mgAll = all.growthPct();
        if (mgAll != null && mgAll < 0) obs.add(new Observation("negative", String.format(Locale.ROOT,
                "The overall market contracted by %.1f%% (%s versus %s).", -mgAll, cur, prev), "Market growth below 0%"));

        // Overall opportunities and risks first, then molecule-level ones.
        List<Signal> opp = new ArrayList<>();
        List<Signal> risk = new ArrayList<>();
        if (k != null && k.shareChangePp() != null && k.shareChangePp() <= -rules.weakeningPp()) {
            opp.add(new Signal("OPPORTUNITY", compName + " is losing market share", String.format(Locale.ROOT,
                    "%s share fell %s to %s across the selected molecules.", compName, pp(-k.shareChangePp()), sh(kSh)),
                    "Competitor share down by at least " + num(rules.weakeningPp()) + " pp", null, null, all.total()));
        }
        if (s != null && s.shareChangePp() != null && s.shareChangePp() <= -rules.shareChangePp()) {
            risk.add(new Signal("RISK", "Strides is losing market share", String.format(Locale.ROOT,
                    "Strides share fell %s to %s across the selected molecules.", pp(-s.shareChangePp()), sh(sSh)),
                    "Strides share down by at least " + num(rules.shareChangePp()) + " pp", null, null, all.total()));
        }
        if (gapAllPrev > 0 && gapAll > 0 && gapAllPrev - gapAll >= rules.shareChangePp()) {
            risk.add(new Signal("RISK", compName + " is closing the market share gap", String.format(Locale.ROOT,
                    "Strides' lead narrowed from %s to %s.", pp(gapAllPrev), pp(gapAll)),
                    "Strides' share lead reduced by at least " + num(rules.shareChangePp()) + " pp", null, null, all.total()));
        }
        if (sg != null && sg < 0 && mgAll != null && mgAll >= rules.growingMarketPct()) {
            risk.add(new Signal("RISK", "Strides sales declining in a growing market", String.format(Locale.ROOT,
                    "Strides %s while the market grew %s.", signedPct(sg), signedPct(mgAll)),
                    "Strides growth below 0% while the market grows", null, null, all.total()));
        }
        if (mgAll != null && mgAll < 0) {
            risk.add(new Signal("RISK", "Overall market contraction", String.format(Locale.ROOT,
                    "The market shrank by %.1f%% (%s → %s)%s.", -mgAll, amount(all.totalPrev(), b), amount(all.total(), b),
                    common == 0 ? "" : String.format(Locale.ROOT, "; %d of the %d common %s are shrinking", commonShrinking, common, plural(common, "molecule"))),
                    "Market growth below 0%", null, null, all.total()));
        }
        opp.addAll(capPerRule(molOpp, 4, 16));
        risk.addAll(capPerRule(molRisk, 4, 16));

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("common", common);
        counts.put("stridesLeads", sLeads);
        counts.put("competitorLeads", cLeads);
        counts.put("stridesOnly", sOnly);
        counts.put("competitorOnly", cOnly);

        Map<String, Object> market = new LinkedHashMap<>();
        market.put("total", all.total());
        market.put("totalPrev", all.totalPrev());
        market.put("growthPct", mgAll);
        market.put("companies", (int) all.companies().stream().filter(x -> x.current() > 0).count());

        out.put("self", false);
        out.put("competitor", Map.of("id", corpId, "name", compName));
        out.put("clientName", sName);
        out.put("basis", b.name());
        out.put("year", y);
        out.put("previousYear", py);
        out.put("periodLabel", analytics.periodName(y));
        out.put("previousLabel", analytics.periodName(py));
        out.put("market", market);
        out.put("strides", s);
        out.put("rival", k);
        out.put("gapPp", gapAll);
        out.put("gapPrevPp", gapAllPrev);
        out.put("counts", counts);
        out.put("annual", annual);
        out.put("monthly", monthly);
        out.put("molecules", mols);
        out.put("observations", levelOnly(obs, comparable(py)));
        out.put("opportunities", levelOnlySignals(opp, comparable(py)));
        out.put("risks", levelOnlySignals(risk, comparable(py)));
        out.put("rules", rules);
        return out;
    }

    /** Strides (s) and the competitor (c) in one period: value, share, rank, and change versus the previous point. */
    private static Map<String, Object> pairPoint(String period, Map<Long, Double> byCorp, long client, long comp, Map<String, Object> prev) {
        double total = byCorp.values().stream().mapToDouble(Double::doubleValue).sum();
        double sv = byCorp.getOrDefault(client, 0.0);
        double cv = byCorp.getOrDefault(comp, 0.0);
        List<Long> ranked = byCorp.entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted(Map.Entry.<Long, Double>comparingByValue().reversed()).map(Map.Entry::getKey).toList();
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("period", period);
        p.put("total", total);
        p.put("s", sv);
        p.put("c", cv);
        p.put("rest", total - sv - cv);
        p.put("s_share", AnalyticsService.share(sv, total));
        p.put("c_share", AnalyticsService.share(cv, total));
        p.put("s_rank", ranked.contains(client) ? ranked.indexOf(client) + 1 : null);
        p.put("c_rank", ranked.contains(comp) ? ranked.indexOf(comp) + 1 : null);
        if (prev != null) {
            p.put("s_chg", AnalyticsService.pct(sv, (double) prev.get("s")));
            p.put("c_chg", AnalyticsService.pct(cv, (double) prev.get("c")));
            p.put("total_chg", AnalyticsService.pct(total, (double) prev.get("total")));
        }
        return p;
    }

    private static String plural(int n, String word) {
        return n == 1 ? word : word + "s";
    }

    private static CompanyStat find(MarketStats s, long id) {
        return s.companies().stream().filter(c -> Objects.equals(c.id(), id)).findFirst().orElse(null);
    }

    private static double shareOf(CompanyStat c, boolean previous) {
        Double v = c == null ? null : previous ? c.sharePrevPct() : c.sharePct();
        return v == null ? 0 : v;
    }

    /** Largest markets first, at most perRule signals from any one rule, at most max in total. */
    private static List<Signal> capPerRule(List<Signal> all, int perRule, int max) {
        Map<String, Integer> used = new HashMap<>();
        List<Signal> out = new ArrayList<>();
        for (Signal x : all.stream().sorted(Comparator.comparingDouble(Signal::impact).reversed()).toList()) {
            if (used.merge(x.rule(), 1, Integer::sum) <= perRule) out.add(x);
            if (out.size() >= max) break;
        }
        return out;
    }

    // ------------------------------------------------------------------ calculations

    private MarketStats stats(List<Row> rows, int y, Basis b, long client) {
        int py = y - 1;
        Map<Long, double[]> agg = new LinkedHashMap<>();
        Map<Long, String> names = new HashMap<>();
        for (Row r : rows) {
            long id = r.id(Dim.CORPORATION);
            names.putIfAbsent(id, r.label(Dim.CORPORATION));
            double[] a = agg.computeIfAbsent(id, k -> new double[6]);
            a[0] += b.of(r, y);
            a[1] += b.of(r, py);
            a[2] += r.sales(y);
            a[3] += r.sales(py);
            a[4] += r.units(y);
            a[5] += r.units(py);
        }
        double total = agg.values().stream().mapToDouble(a -> a[0]).sum();
        double totalPrev = agg.values().stream().mapToDouble(a -> a[1]).sum();
        Map<Long, Integer> rank = ranks(agg, 0);
        Map<Long, Integer> prevRank = ranks(agg, 1);
        List<CompanyStat> list = new ArrayList<>();
        for (Map.Entry<Long, double[]> e : agg.entrySet()) {
            double[] a = e.getValue();
            if (a[0] == 0 && a[1] == 0) continue;
            Double sh = AnalyticsService.share(a[0], total);
            Double shp = AnalyticsService.share(a[1], totalPrev);
            list.add(new CompanyStat(e.getKey(), names.get(e.getKey()), e.getKey() == client, a[0], a[1],
                    AnalyticsService.pct(a[0], a[1]), sh, shp, sh == null || shp == null ? null : sh - shp,
                    rank.get(e.getKey()), prevRank.get(e.getKey()), a[2], a[3], a[4], a[5]));
        }
        list.sort(Comparator.comparingDouble(CompanyStat::current).reversed()
                .thenComparing(Comparator.comparingDouble(CompanyStat::previous).reversed()));
        CompanyStat c = list.stream().filter(CompanyStat::client).findFirst().orElse(null);
        return new MarketStats(total, totalPrev, list, c);
    }

    private static Map<Long, Integer> ranks(Map<Long, double[]> agg, int idx) {
        List<Map.Entry<Long, double[]>> sorted = agg.entrySet().stream().filter(e -> e.getValue()[idx] > 0)
                .sorted(Comparator.comparingDouble((Map.Entry<Long, double[]> e) -> e.getValue()[idx]).reversed()).toList();
        Map<Long, Integer> out = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) out.put(sorted.get(i).getKey(), i + 1);
        return out;
    }

    private static List<Row> aggregateByCorporation(List<Row> famCorp) {
        // stats() sums rows per corporation, so family-level rows can be passed directly.
        return famCorp;
    }

    /** The competitor immediately above Strides (or #2 when Strides leads; the leader when Strides is absent). */
    private static CompanyStat closestCompetitor(MarketStats s) {
        CompanyStat c = s.client();
        if (c == null || c.rank() == null) return s.leader() == null || s.leader().client() ? null : s.leader();
        return c.rank() == 1 ? s.byRank(2) : s.byRank(c.rank() - 1);
    }

    /** Strides share minus the closest competitor's share (positive = Strides ahead). */
    private static Double gap(CompanyStat c, CompanyStat closest) {
        if (closest == null || closest.sharePct() == null) return null;
        double cs = c == null || c.sharePct() == null ? 0 : c.sharePct();
        return cs - closest.sharePct();
    }

    private String status(CompanyStat c) {
        if (c == null || c.current() <= 0) return c != null && c.previous() > 0 ? "EXITED" : "NOT_PRESENT";
        if (Objects.equals(c.rank(), 1)) return "LEADER";
        if (c.shareChangePp() != null && c.shareChangePp() >= rules.shareChangePp()) return "GAINING";
        if (c.shareChangePp() != null && c.shareChangePp() <= -rules.shareChangePp()) return "LOSING";
        return "STABLE";
    }

    // ------------------------------------------------------------------ rules: no earlier period

    /** True when the loaded file has the period before {@code py + 1}, so changes can be measured. */
    private boolean comparable(int py) {
        return analytics.years().contains(py);
    }

    /** Rules that only need the current period (rank, presence, who sells more); all others compare with the previous one. */
    private static boolean levelRule(String rule) {
        if (rule == null) return false;
        String r = rule.toLowerCase(Locale.ROOT);
        if (r.contains("growth") || r.contains("change") || r.contains("versus") || r.contains("gain") || r.contains("los")
                || r.contains("fell") || r.contains("year") || r.contains("narrow") || r.contains("reduced")) return false;
        return r.startsWith("rank") || r.equals("strides not present") || r.equals("competitor sales = 0")
                || r.equals("count of molecules by who sells more") || r.equals("strides rank #1")
                || r.equals("competitor present, strides absent");
    }

    private static List<Observation> levelOnly(List<Observation> obs, boolean comparable) {
        if (comparable) return obs;
        List<Observation> out = new ArrayList<>();
        out.add(new Observation("neutral", "The loaded file has no earlier period to compare with, so growth, share change"
                + " and rank movement are not shown. These observations use the current period only.", "No earlier period in the data"));
        obs.stream().filter(o -> levelRule(o.rule())).forEach(out::add);
        return out;
    }

    private static List<Signal> levelOnlySignals(List<Signal> sig, boolean comparable) {
        return comparable ? sig : sig.stream().filter(x -> levelRule(x.rule())).toList();
    }

    // ------------------------------------------------------------------ rules: observations

    private List<Observation> observe(MarketStats s, Basis b, String cur, String prev, String where) {
        List<Observation> out = new ArrayList<>();
        CompanyStat c = s.client();
        CompanyStat leader = s.leader();
        Double mg = s.growthPct();
        double t = rules.shareChangePp();
        String shareRule = "Share change of at least ±" + num(t) + " pp versus " + prev + " (" + basisWord(b) + ")";

        if (c == null || c.current() <= 0) {
            if (c != null && c.previous() > 0) {
                out.add(new Observation("negative", String.format(Locale.ROOT,
                        "Strides had no sales %s in %s, after %s in %s.", where, cur, amount(c.previous(), b), prev),
                        "Strides sales fell to zero"));
            } else {
                out.add(new Observation("neutral", "Strides has no sales " + where + " in " + cur + ".", "Strides not present"));
            }
            if (leader != null) {
                out.add(new Observation("neutral", String.format(Locale.ROOT, "%s leads with %s share%s.", leader.name(),
                        sh(leader.sharePct()), mg == null ? "" : String.format(Locale.ROOT, "; the market changed %s versus %s", signedPct(mg), prev)),
                        "Rank #1 by " + basisWord(b)));
            }
            threats(s, out, prev, b);
            return out;
        }

        Double d = c.shareChangePp();
        if (c.previous() <= 0) {
            out.add(new Observation("positive", String.format(Locale.ROOT, "Strides is a new entrant %s: it had no sales in %s and now holds %s share (#%d).",
                    where, prev, sh(c.sharePct()), c.rank()), "No Strides sales in " + prev));
            d = null;
        } else if (d != null && d >= t) {
            out.add(new Observation("positive", String.format(Locale.ROOT, "Strides gained %s of market share %s versus %s (%s → %s).",
                    pp(d), where, prev, sh(c.sharePrevPct()), sh(c.sharePct())), shareRule));
        } else if (d != null && d <= -t) {
            out.add(new Observation("negative", String.format(Locale.ROOT, "Strides lost %s of market share %s versus %s (%s → %s).",
                    pp(-d), where, prev, sh(c.sharePrevPct()), sh(c.sharePct())), shareRule));
        } else if (d != null) {
            out.add(new Observation("neutral", String.format(Locale.ROOT, "Strides' market share %s was stable at %s (%s versus %s).",
                    where, sh(c.sharePct()), signedPp(d), prev), shareRule));
        }

        Double cg = c.growthPct();
        if (cg != null && mg != null) {
            if (cg - mg >= 0.5) {
                out.add(new Observation("positive", String.format(Locale.ROOT, "Strides is outperforming the market: %s growth versus %s for the market.",
                        signedPct(cg), signedPct(mg)), "Strides growth above market growth"));
            } else if (mg - cg >= 0.5) {
                out.add(new Observation("negative", String.format(Locale.ROOT, "Strides is growing slower than the market: %s versus %s for the market.",
                        signedPct(cg), signedPct(mg)), "Strides growth below market growth"));
            }
            if (mg < 0 && d != null && d >= t) {
                out.add(new Observation("positive", String.format(Locale.ROOT,
                        "Strides is gaining market share despite a declining market (market %s).", signedPct(mg)),
                        "Market growth below 0% while Strides gains share"));
            }
            if (mg >= rules.growingMarketPct() && d != null && d <= -t) {
                out.add(new Observation("negative", String.format(Locale.ROOT,
                        "The market grew %s but Strides lost share, so competitors are capturing the growth.", signedPct(mg)),
                        "Market growth of at least " + num(rules.growingMarketPct()) + "% while Strides loses share"));
            }
        }

        Integer r = c.rank();
        Integer pr = c.prevRank();
        if (r != null && pr != null && !r.equals(pr)) {
            if (r < pr) {
                List<String> overtaken = s.competitors().stream()
                        .filter(k -> k.prevRank() != null && k.prevRank() < pr && (k.rank() == null || k.rank() > r))
                        .map(CompanyStat::name).limit(3).toList();
                out.add(new Observation("positive", String.format(Locale.ROOT, "Strides moved up from #%d to #%d%s.", pr, r,
                        overtaken.isEmpty() ? "" : ", overtaking " + String.join(", ", overtaken)), "Rank change versus " + prev));
            } else {
                List<String> by = s.competitors().stream()
                        .filter(k -> k.rank() != null && k.rank() < r && (k.prevRank() == null || k.prevRank() > pr))
                        .map(CompanyStat::name).limit(3).toList();
                out.add(new Observation("negative", String.format(Locale.ROOT, "Strides slipped from #%d to #%d%s.", pr, r,
                        by.isEmpty() ? "" : ", overtaken by " + String.join(", ", by)), "Rank change versus " + prev));
            }
        }

        CompanyStat closest = closestCompetitor(s);
        if (Objects.equals(r, 1)) {
            out.add(new Observation("positive", closest == null
                    ? String.format(Locale.ROOT, "Strides is the only company with sales %s.", where)
                    : String.format(Locale.ROOT, "Strides leads %s with %s share, %s ahead of %s.", where, sh(c.sharePct()),
                    pp(gap(c, closest)), closest.name()), "Rank #1 by " + basisWord(b)));
        } else if (leader != null && closest != null) {
            out.add(new Observation("neutral", String.format(Locale.ROOT, "%s leads with %s share. Strides is #%d, %s behind %s.",
                    leader.name(), sh(leader.sharePct()), r, pp(-gap(c, closest)), closest.name()), "Rank by " + basisWord(b)));
        }

        if (cg != null) {
            List<CompanyStat> faster = s.competitors().stream()
                    .filter(k -> k.sharePct() != null && k.sharePct() >= rules.minRelevantSharePct() && k.growthPct() != null
                            && k.growthPct() > cg + rules.fasterGrowthPp())
                    .limit(3).toList();
            if (!faster.isEmpty()) {
                out.add(new Observation("negative", String.format(Locale.ROOT, "%s %s growing faster than Strides (%s).",
                        faster.stream().map(k -> k.name() + " (" + signedPct(k.growthPct()) + ")").collect(Collectors.joining(", ")),
                        faster.size() == 1 ? "is" : "are", signedPct(cg)),
                        "Competitor with at least " + num(rules.minRelevantSharePct()) + "% share growing " + num(rules.fasterGrowthPp()) + " points faster than Strides"));
            }
        }
        threats(s, out, prev, b);
        return out;
    }

    private void threats(MarketStats s, List<Observation> out, String prev, Basis b) {
        s.competitors().stream()
                .filter(k -> k.sharePct() != null && k.sharePct() >= rules.minRelevantSharePct() && k.shareChangePp() != null
                        && k.shareChangePp() >= rules.shareChangePp()
                        && (k.growthPct() == null || k.growthPct() >= rules.rapidGrowthPct()))
                .sorted(Comparator.comparingDouble(CompanyStat::shareChangePp).reversed()).limit(2)
                .forEach(k -> out.add(new Observation("negative", String.format(Locale.ROOT,
                        "%s is emerging as a competitive threat: share up %s to %s%s.", k.name(), pp(k.shareChangePp()), sh(k.sharePct()),
                        k.growthPct() == null ? " as a new entrant" : String.format(Locale.ROOT, ", with %s growth", signedPct(k.growthPct()))),
                        "Competitor with at least " + num(rules.minRelevantSharePct()) + "% share, gaining " + num(rules.shareChangePp())
                                + " pp or more and growing " + num(rules.rapidGrowthPct()) + "% or more")));
    }

    // ------------------------------------------------------------------ rules: opportunities and risks

    private List<Signal> signals(MarketStats s, Long famId, String fam, Basis b, String cur, String prev) {
        List<Signal> out = new ArrayList<>();
        CompanyStat c = s.client();
        Double mg = s.growthPct();
        double impact = s.total();
        boolean present = c != null && c.current() > 0;
        CompanyStat closest = closestCompetitor(s);

        if (present && Objects.equals(c.rank(), 1)) {
            out.add(new Signal("OPPORTUNITY", "Market leadership", closest == null
                    ? String.format(Locale.ROOT, "Strides is the only supplier of %s.", fam)
                    : String.format(Locale.ROOT, "Strides leads %s with %s share, %s ahead of %s.", fam, sh(c.sharePct()),
                    pp(gap(c, closest)), closest.name()), "Rank #1 by " + basisWord(b), famId, fam, impact));
        }
        if (present && c.previous() > 0 && c.shareChangePp() != null && c.shareChangePp() >= rules.shareChangePp()) {
            out.add(new Signal("OPPORTUNITY", "Increasing market share", String.format(Locale.ROOT,
                    "Strides share in %s rose %s to %s versus %s.", fam, pp(c.shareChangePp()), sh(c.sharePct()), prev),
                    "Share gain of at least " + num(rules.shareChangePp()) + " pp", famId, fam, impact));
        }
        if (present && c.shareChangePp() != null && c.shareChangePp() <= -rules.shareChangePp()) {
            out.add(new Signal("RISK", "Declining market share", String.format(Locale.ROOT,
                    "Strides share in %s fell %s to %s versus %s.", fam, pp(-c.shareChangePp()), sh(c.sharePct()), prev),
                    "Share loss of at least " + num(rules.shareChangePp()) + " pp", famId, fam, impact));
        }
        if (c != null && c.current() <= 0 && c.previous() > 0) {
            out.add(new Signal("RISK", "Position lost", String.format(Locale.ROOT,
                    "Strides had %s in %s in %s and none in %s.", amount(c.previous(), b), fam, prev, cur),
                    "Strides sales fell to zero", famId, fam, impact));
        }
        if (mg != null && mg >= rules.growingMarketPct() && (!present || (c.sharePct() != null && c.sharePct() < rules.lowSharePct()))) {
            out.add(new Signal("OPPORTUNITY", present ? "Growing market, low Strides share" : "Growing market without Strides",
                    present ? String.format(Locale.ROOT, "%s grew %s to %s while Strides holds only %s.", fam, signedPct(mg), amount(s.total(), b), sh(c.sharePct()))
                            : String.format(Locale.ROOT, "%s grew %s to %s and Strides has no sales in it.", fam, signedPct(mg), amount(s.total(), b)),
                    "Market growth of at least " + num(rules.growingMarketPct()) + "% and Strides share below " + num(rules.lowSharePct()) + "%",
                    famId, fam, impact));
        }
        if (present && c.growthPct() != null && mg != null && c.growthPct() < mg - rules.fasterGrowthPp()) {
            out.add(new Signal("RISK", "Underperforming the market", String.format(Locale.ROOT,
                    "Strides %s in %s versus %s for the market.", signedPct(c.growthPct()), fam, signedPct(mg)),
                    "Strides growth more than " + num(rules.fasterGrowthPp()) + " points below market growth", famId, fam, impact));
        }
        s.competitors().stream()
                .filter(k -> k.sharePct() != null && k.sharePct() >= rules.minRelevantSharePct()
                        && (k.growthPct() == null ? k.previous() <= 0 : k.growthPct() >= rules.rapidGrowthPct()))
                .sorted(Comparator.comparingDouble(CompanyStat::current).reversed()).limit(2)
                .forEach(k -> out.add(new Signal("RISK", "Rapidly growing competitor: " + k.name(), String.format(Locale.ROOT,
                        "%s %s in %s and now holds %s share%s.", k.name(),
                        k.growthPct() == null ? "entered" : "grew " + signedPct(k.growthPct()), fam, sh(k.sharePct()),
                        k.shareChangePp() == null ? "" : " (" + signedPp(k.shareChangePp()) + ")"),
                        "Competitor with at least " + num(rules.minRelevantSharePct()) + "% share growing " + num(rules.rapidGrowthPct()) + "% or more",
                        famId, fam, impact)));
        s.competitors().stream()
                .filter(k -> k.sharePrevPct() != null && k.sharePrevPct() >= rules.minRelevantSharePct()
                        && k.shareChangePp() != null && k.shareChangePp() <= -rules.weakeningPp())
                .sorted(Comparator.comparingDouble(CompanyStat::shareChangePp)).limit(2)
                .forEach(k -> out.add(new Signal("OPPORTUNITY", "Weakening competitor: " + k.name(), String.format(Locale.ROOT,
                        "%s lost %s of share in %s (%s → %s), which opens room for Strides.", k.name(), pp(-k.shareChangePp()), fam,
                        sh(k.sharePrevPct()), sh(k.sharePct())),
                        "Competitor with at least " + num(rules.minRelevantSharePct()) + "% share losing " + num(rules.weakeningPp()) + " pp or more",
                        famId, fam, impact)));
        return out;
    }

    private static boolean isCompetitorSignal(Signal x) {
        return x.title().startsWith("Rapidly growing competitor") || x.title().startsWith("Weakening competitor");
    }

    /** Largest markets first; Strides' own signals take priority and competitor signals fill at most a third. */
    private static List<Signal> top(List<Signal> all, String kind, int n) {
        Comparator<Signal> bySize = Comparator.comparingDouble(Signal::impact).reversed();
        List<Signal> own = all.stream().filter(x -> x.kind().equals(kind) && !isCompetitorSignal(x)).sorted(bySize).toList();
        List<Signal> comp = all.stream().filter(x -> x.kind().equals(kind) && isCompetitorSignal(x)).sorted(bySize).toList();
        int compSlots = Math.max(n / 3, n - own.size());
        List<Signal> out = new ArrayList<>(own.subList(0, Math.min(own.size(), n - Math.min(compSlots, comp.size()))));
        out.addAll(comp.subList(0, Math.min(comp.size(), n - out.size())));
        return out; // Strides' own position first, then competitor moves
    }

    private Map<Long, String> moleculeNames() {
        Map<Long, String> out = new HashMap<>();
        jdbc.query("SELECT pf.id, m.name FROM md_product_family pf JOIN md_molecule m ON m.id = pf.molecule_id", Map.of(),
                rs -> {
                    out.put(rs.getLong(1), rs.getString(2));
                });
        return out;
    }

    // ------------------------------------------------------------------ text formatting

    private static String basisWord(Basis b) {
        return b == Basis.VOLUME ? "volume (units)" : "value (US$)";
    }

    static String compact(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.ROOT, "%.1fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.ROOT, "%.0fK", v / 1e3);
        return String.format(Locale.ROOT, "%.0f", v);
    }

    private static String amount(double v, Basis b) {
        return b == Basis.VOLUME ? compact(v) + " units" : "$" + compact(v);
    }

    private static String sh(Double v) {
        return v == null ? "–" : String.format(Locale.ROOT, "%.1f%%", v);
    }

    private static String pp(Double v) {
        return v == null ? "–" : String.format(Locale.ROOT, Math.abs(v) < 0.1 ? "%.2f pp" : "%.1f pp", v);
    }

    private static String signedPp(Double v) {
        return v == null ? "–" : String.format(Locale.ROOT, "%+.1f pp", v);
    }

    private static String signedPct(Double v) {
        return v == null ? "–" : String.format(Locale.ROOT, "%+.1f%%", v);
    }

    private static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
