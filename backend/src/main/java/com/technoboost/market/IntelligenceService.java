package com.technoboost.market;

import com.technoboost.market.AnalyticsService.CorporationRow;
import com.technoboost.market.AnalyticsService.FamilyRow;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketCube.Row;
import com.technoboost.system.SettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Deterministic data intelligence: pattern recognition (4-4-5 reporting
 * calendar), anomaly detection, statistical forecasts, risk identification and
 * data quality profiling. These results are facts/statistics, not AI text; the
 * AI layer only narrates them.
 */
@Service
@RequiredArgsConstructor
public class IntelligenceService {

    private final MarketCube cube;
    private final AnalyticsService analytics;
    private final SettingService settings;
    private final BatchContext batch;
    private final NamedParameterJdbcTemplate jdbc;

    public record Anomaly(String series, Long familyId, String family, String corporation, String month, double value,
                          double expected, double zScore, Double momPct, String direction, String severity) {
    }

    public record ForecastPoint(String period, Double actual, Double forecast, Double lower, Double upper) {
    }

    public record Forecast(String series, String method, double rSquared, boolean weekAdjusted,
                           List<ForecastPoint> points, String note) {
    }

    public record Risk(String type, String severity, String title, String detail, Long familyId, String family,
                       Double metric) {
    }

    // ------------------------------------------------------------------ calendar pattern

    /**
     * IQVIA monthly data commonly follows a 4-4-5 week calendar: quarter-end months
     * hold five weeks. Detected from the data when quarter-end months average 15–40% above other months.
     */
    public Map<String, Object> calendarPattern(MarketFilter f) {
        List<Row> total = cube.monthly(f);
        Map<String, Object> out = new LinkedHashMap<>();
        if (total.isEmpty()) {
            out.put("detected", false);
            return out;
        }
        Row t = total.get(0);
        double qe = 0, other = 0;
        int nq = 0, no = 0;
        for (Map.Entry<LocalDate, MarketCube.Measures> e : t.months.entrySet()) {
            if (e.getKey().getMonthValue() % 3 == 0) {
                qe += e.getValue().sales;
                nq++;
            } else {
                other += e.getValue().sales;
                no++;
            }
        }
        double ratio = nq == 0 || no == 0 || other == 0 ? 1 : (qe / nq) / (other / no);
        boolean detected = ratio >= 1.15 && ratio <= 1.40;
        out.put("detected", detected);
        out.put("quarterEndRatio", ratio);
        out.put("description", detected
                ? String.format("Quarter-end months average %.0f%% above other months, consistent with a 4-4-5 week reporting calendar (5-week months). Monthly comparisons are week-adjusted.", (ratio - 1) * 100)
                : "No 4-4-5 week pattern detected; monthly values are compared as reported.");
        return out;
    }

    private boolean weekAdjust(MarketFilter f) {
        return Boolean.TRUE.equals(calendarPattern(MarketFilter.none().withYear(f == null ? null : f.year())).get("detected"));
    }

    private static double weeks(LocalDate m, boolean adjust) {
        return adjust ? (m.getMonthValue() % 3 == 0 ? 5 : 4) : 1;
    }

    // ------------------------------------------------------------------ anomalies

    public List<Anomaly> anomalies(MarketFilter f, int limit) {
        double zMin = settings.getDouble(SettingService.ANOMALY_Z, 2.5);
        double minSales = settings.getDouble(SettingService.ANOMALY_MIN_SALES, 100000);
        double swing = settings.getDouble(SettingService.MOM_SWING, 50);
        boolean adjust = weekAdjust(f);
        long client = analytics.clientId();
        List<Anomaly> out = new ArrayList<>();
        // Market series per family + client series per family
        List<Row> rows = cube.monthly(f, Dim.FAMILY, Dim.CORPORATION);
        Map<Long, List<Row>> byFamily = rows.stream().collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY)));
        List<LocalDate> months = analytics.months();
        for (List<Row> list : byFamily.values()) {
            String fam = list.get(0).label(Dim.FAMILY);
            Long fid = list.get(0).id(Dim.FAMILY);
            double[] market = new double[months.size()];
            double[] cl = new double[months.size()];
            for (int i = 0; i < months.size(); i++) {
                for (Row r : list) {
                    double v = r.monthSales(months.get(i));
                    market[i] += v;
                    if (r.id(Dim.CORPORATION) == client) cl[i] += v;
                }
            }
            detect(out, "Market", fid, fam, null, market, months, adjust, zMin, swing, minSales);
            detect(out, "Client", fid, fam, analytics.clientName(), cl, months, adjust, zMin, swing, minSales);
        }
        out.sort(Comparator.comparingDouble((Anomaly a) -> Math.abs(a.zScore())).reversed());
        return out.stream().limit(limit).toList();
    }

    private void detect(List<Anomaly> out, String series, Long fid, String fam, String corp, double[] raw,
                        List<LocalDate> months, boolean adjust, double zMin, double swing, double minSales) {
        double total = 0;
        for (double v : raw) total += v;
        if (total < minSales || months.size() < 6) return;
        double[] x = new double[raw.length];
        for (int i = 0; i < raw.length; i++) x[i] = raw[i] / weeks(months.get(i), adjust);
        double mean = 0;
        for (double v : x) mean += v;
        mean /= x.length;
        double var = 0;
        for (double v : x) var += (v - mean) * (v - mean);
        double sd = Math.sqrt(var / Math.max(1, x.length - 1));
        if (sd == 0) return;
        for (int i = 0; i < x.length; i++) {
            double z = (x[i] - mean) / sd;
            Double mom = i == 0 || x[i - 1] == 0 ? null : (x[i] - x[i - 1]) / x[i - 1] * 100;
            boolean zHit = Math.abs(z) >= zMin;
            boolean swingHit = mom != null && Math.abs(mom) >= swing && Math.abs(z) >= 1.5;
            if (zHit || swingHit) {
                String sev = Math.abs(z) >= zMin + 1 ? "HIGH" : zHit ? "MEDIUM" : "LOW";
                out.add(new Anomaly(series, fid, fam, corp, months.get(i).toString().substring(0, 7), raw[i],
                        mean * weeks(months.get(i), adjust), z, mom, z > 0 ? "SPIKE" : "DROP", sev));
            }
        }
    }

    // ------------------------------------------------------------------ forecast

    /** Linear-trend projection (least squares) on week-adjusted monthly sales, 3 months ahead, ~95% band. */
    public Forecast forecast(MarketFilter f, boolean clientOnly, int horizon) {
        MarketFilter ff = clientOnly ? f.withCorporation(analytics.clientId()) : f;
        List<Row> rows = cube.monthly(ff);
        List<LocalDate> months = analytics.months();
        boolean adjust = weekAdjust(f);
        String series = clientOnly ? analytics.clientName() : "Market";
        if (rows.isEmpty() || months.size() < 6) {
            return new Forecast(series, "insufficient history", 0, adjust, List.of(), "At least 6 months of history are needed");
        }
        Row r = rows.get(0);
        int n = months.size();
        double[] y = new double[n];
        for (int i = 0; i < n; i++) y[i] = r.monthSales(months.get(i)) / weeks(months.get(i), adjust);
        double mx = (n - 1) / 2.0, my = 0;
        for (double v : y) my += v;
        my /= n;
        double sxy = 0, sxx = 0;
        for (int i = 0; i < n; i++) {
            sxy += (i - mx) * (y[i] - my);
            sxx += (i - mx) * (i - mx);
        }
        double slope = sxx == 0 ? 0 : sxy / sxx;
        double intercept = my - slope * mx;
        double ssRes = 0, ssTot = 0;
        for (int i = 0; i < n; i++) {
            double fit = intercept + slope * i;
            ssRes += (y[i] - fit) * (y[i] - fit);
            ssTot += (y[i] - my) * (y[i] - my);
        }
        double r2 = ssTot == 0 ? 0 : 1 - ssRes / ssTot;
        double se = Math.sqrt(ssRes / Math.max(1, n - 2));
        List<ForecastPoint> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            pts.add(new ForecastPoint(months.get(i).toString().substring(0, 7), r.monthSales(months.get(i)),
                    null, null, null));
        }
        for (int h = 1; h <= horizon; h++) {
            LocalDate m = months.get(n - 1).plusMonths(h);
            double w = weeks(m, adjust);
            double fc = Math.max(0, (intercept + slope * (n - 1 + h)) * w);
            double band = 1.96 * se * w * Math.sqrt(1 + 1.0 / n + Math.pow(n - 1 + h - mx, 2) / sxx);
            pts.add(new ForecastPoint(m.toString().substring(0, 7), null, fc, Math.max(0, fc - band), fc + band));
        }
        return new Forecast(series, "Linear trend (least squares)" + (adjust ? " on week-adjusted values" : ""), r2, adjust, pts,
                "Statistical projection from " + n + " months of history; not a business plan. R² = " + String.format("%.2f", r2) + ".");
    }

    // ------------------------------------------------------------------ risks

    public List<Risk> risks(MarketFilter f) {
        List<Risk> out = new ArrayList<>();
        int y = analytics.year(f);
        List<FamilyRow> families = analytics.portfolio(f);
        for (FamilyRow r : families) {
            if (r.shareChangePp() != null && r.shareChangePp() <= -2 && r.clientSalesPrev() > 250_000) {
                out.add(new Risk("SHARE_LOSS", r.shareChangePp() <= -5 ? "HIGH" : "MEDIUM",
                        "Share loss in " + r.name(),
                        String.format("Strides share fell %.1f pp to %.1f%% (MAT %d vs MAT %d).", -r.shareChangePp(),
                                r.sharePct() == null ? 0 : r.sharePct(), y, y - 1), r.id(), r.name(), r.shareChangePp()));
            }
            if (r.clientGrowthPct() != null && r.clientGrowthPct() <= -15 && r.clientSalesPrev() > 500_000) {
                out.add(new Risk("SALES_DECLINE", r.clientGrowthPct() <= -30 ? "HIGH" : "MEDIUM",
                        "Strides sales decline in " + r.name(),
                        String.format("Strides sales down %.1f%% to $%,.0f.", -r.clientGrowthPct(), r.clientSales()),
                        r.id(), r.name(), r.clientGrowthPct()));
            }
            if (r.priceChangePct() != null && r.priceChangePct() <= -15 && r.marketSales() > 1_000_000) {
                out.add(new Risk("PRICE_EROSION", r.priceChangePct() <= -30 ? "HIGH" : "MEDIUM",
                        "Price erosion in " + r.name(),
                        String.format("Market price per unit fell %.1f%% year on year.", -r.priceChangePct()),
                        r.id(), r.name(), r.priceChangePct()));
            }
            if ("EXITED".equals(r.position())) {
                out.add(new Risk("EXIT", "HIGH", "No Strides sales in " + r.name(),
                        String.format("Strides had $%,.0f in MAT %d and none in MAT %d.", r.clientSalesPrev(), y - 1, y),
                        r.id(), r.name(), r.clientSalesPrev()));
            }
        }
        // New entrants in Strides families
        long client = analytics.clientId();
        List<Row> famCorp = cube.annual(f, Dim.FAMILY, Dim.CORPORATION);
        Set<Long> clientFamilies = famCorp.stream().filter(r -> r.id(Dim.CORPORATION) == client && r.sales(y) > 0)
                .map(r -> r.id(Dim.FAMILY)).collect(Collectors.toSet());
        Map<Long, Double> familyMarket = famCorp.stream().collect(Collectors.groupingBy(r -> r.id(Dim.FAMILY),
                Collectors.summingDouble(r -> r.sales(y))));
        for (Row r : famCorp) {
            if (!clientFamilies.contains(r.id(Dim.FAMILY)) || r.id(Dim.CORPORATION) == client) continue;
            boolean earlier = r.years.entrySet().stream().anyMatch(e -> e.getKey() < y && e.getValue().sales > 0);
            double share = familyMarket.getOrDefault(r.id(Dim.FAMILY), 0.0) == 0 ? 0 : r.sales(y) / familyMarket.get(r.id(Dim.FAMILY)) * 100;
            if (!earlier && r.sales(y) > 0 && share >= 2) {
                out.add(new Risk("NEW_ENTRANT", share >= 10 ? "HIGH" : "MEDIUM",
                        "New competitor in " + r.label(Dim.FAMILY) + ": " + r.label(Dim.CORPORATION),
                        String.format("%s entered in MAT %d with $%,.0f (%.1f%% share).", r.label(Dim.CORPORATION), y, r.sales(y), share),
                        r.id(Dim.FAMILY), r.label(Dim.FAMILY), share));
            }
        }
        Map<String, Integer> sevOrder = Map.of("HIGH", 0, "MEDIUM", 1, "LOW", 2);
        out.sort(Comparator.comparing((Risk r) -> sevOrder.getOrDefault(r.severity(), 3))
                .thenComparing(r -> -Math.abs(r.metric() == null ? 0 : r.metric())));
        return out;
    }

    // ------------------------------------------------------------------ data quality

    public Map<String, Object> dataQuality() {
        long b = batch.current();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("batch", jdbc.queryForMap("""
                SELECT id, file_name AS "fileName", period_label AS "periodLabel", total_rows AS "totalRows", loaded_rows AS "loadedRows",
                  error_rows AS "errorRows", warning_rows AS "warningRows", dq_score AS "dqScore", reconciliation_status AS "reconciliation"
                FROM imp_batch WHERE id = :b""", Map.of("b", b)));
        out.put("issuesByRule", jdbc.queryForList("""
                SELECT severity, rule_code AS "ruleCode", COUNT(*) AS count, MIN(message) AS example, MIN(field_name) AS field,
                  SUM(CASE WHEN status = 'OPEN' THEN 1 ELSE 0 END) AS open
                FROM imp_issue WHERE batch_id = :b GROUP BY severity, rule_code
                ORDER BY CASE severity WHEN 'ERROR' THEN 0 WHEN 'WARNING' THEN 1 ELSE 2 END, COUNT(*) DESC""", Map.of("b", b)));
        Map<String, Object> completeness = jdbc.queryForMap("""
                SELECT COUNT(*) AS records,
                  SUM(CASE WHEN s.strength IS NULL THEN 1 ELSE 0 END) AS "missingStrength",
                  SUM(CASE WHEN r.mapping_derived THEN 1 ELSE 0 END) AS "derivedMapping",
                  SUM(CASE WHEN NOT EXISTS (SELECT 1 FROM mkt_annual_value a WHERE a.record_id = r.id AND a.mat_year = :y AND a.sales_usd IS NOT NULL) THEN 1 ELSE 0 END) AS "noLatestSales",
                  SUM(CASE WHEN NOT EXISTS (SELECT 1 FROM mkt_monthly_value m WHERE m.record_id = r.id) THEN 1 ELSE 0 END) AS "noMonthlyData"
                FROM mkt_record r JOIN md_sku s ON s.id = r.sku_id WHERE r.batch_id = :b""",
                Map.of("b", b, "y", batch.latestYear(b)));
        out.put("completeness", completeness);
        out.put("duplicates", jdbc.queryForMap("""
                SELECT COUNT(*) AS "ndcChannelRepeats" FROM (
                  SELECT s.ndc_label, r.channel_id FROM mkt_record r JOIN md_sku s ON s.id = r.sku_id WHERE r.batch_id = :b
                  GROUP BY s.ndc_label, r.channel_id HAVING COUNT(*) > 1) x""", Map.of("b", b)));
        out.put("lifecycle", analytics.lifecycle(MarketFilter.none()));
        out.put("calendar", calendarPattern(MarketFilter.none()));
        return out;
    }
}
