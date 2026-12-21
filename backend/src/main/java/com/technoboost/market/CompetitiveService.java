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
        String cur = "MAT " + y;
        String prev = "MAT " + py;

        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        // Overall market = all tracked molecules in the filter, aggregated by company.
        MarketStats overall = stats(aggregateByCorporation(famCorp), y, b, client);

        Map<Long, List<Row>> byFamily = famCorp.stream()
                .collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY), LinkedHashMap::new, Collectors.toList()));
        Map<Long, String> molecules = moleculeNames();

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

        List<Signal> opps = top(signals, "OPPORTUNITY", 12);
        List<Signal> risks = top(signals, "RISK", 12);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("basis", b.name());
        out.put("year", y);
        out.put("previousYear", py);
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
        String cur = "MAT " + y;
        String prev = "MAT " + py;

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
            annualPoints.add(point("MAT " + yy, rows, keyOf, r -> b.of(r, year), r -> r.sales(year), r -> r.units(year), null));
        }
        // Ranks per year for the trend tooltip.
        for (int i = 0; i < years.size(); i++) addRanks(annualPoints.get(i), rows, keyOf, b, years.get(i));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("family", family);
        out.put("basis", b.name());
        out.put("year", y);
        out.put("previousYear", py);
        out.put("kpis", kpis);
        out.put("series", series);
        out.put("annual", annualPoints);
        out.put("monthly", monthly(ff, y, b, client, keyOf));
        out.put("companies", s.companies().stream().filter(k -> k.current() > 0 || k.previous() > 0).toList());
        out.put("insights", observe(s, b, cur, prev, "in this molecule"));
        out.put("signals", signals(s, familyId, (String) family.get("name"), b, cur, prev));
        out.put("rules", rules);
        return out;
    }

    private Map<String, Object> monthly(MarketFilter ff, int y, Basis b, long client, Map<Long, String> keyOf) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<LocalDate> all = analytics.months();
        if (all.isEmpty()) {
            out.put("available", false);
            out.put("message", "This dataset has no monthly values.");
            return out;
        }
        int latestYear = analytics.years().get(analytics.years().size() - 1);
        LocalDate lastMonth = all.get(all.size() - 1);
        LocalDate end = lastMonth.minusYears(latestYear - y);
        LocalDate start = end.minusMonths(12);
        List<LocalDate> window = all.stream().filter(m -> !m.isAfter(end) && m.isAfter(start)).toList();
        window = window.subList(Math.max(0, window.size() - 6), window.size());
        if (window.size() < 2) {
            out.put("available", false);
            out.put("message", String.format(Locale.ROOT,
                    "Monthly values in this dataset cover %s to %s only, so the last 6 months of MAT %d are not available.",
                    all.get(0).toString().substring(0, 7), lastMonth.toString().substring(0, 7), y));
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
