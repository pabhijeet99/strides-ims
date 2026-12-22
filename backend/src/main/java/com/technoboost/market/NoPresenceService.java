package com.technoboost.market;

import com.technoboost.common.SqlWhere;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketCube.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "No presence" SKUs: products (molecule x form x strength) that sell in the loaded
 * market data but that Strides does not sell in the selected period. Purely
 * calculated from the data; no AI and no estimates.
 */
@Service
@RequiredArgsConstructor
public class NoPresenceService {

    private final MarketCube cube;
    private final AnalyticsService analytics;
    private final NamedParameterJdbcTemplate jdbc;

    public record GapRow(String key, Long familyId, String family, String form, String strength, String type,
                         boolean stridesInMolecule, boolean stridesSoldBefore, double marketSales, double marketSalesPrev,
                         Double marketGrowthPct, double units, int suppliers, String leader, Double leaderSharePct,
                         String packSizes, int ndcs) {
    }

    public Map<String, Object> noPresence(MarketFilter f) {
        int y = analytics.year(f);
        int py = y - 1;
        boolean comparable = analytics.years().contains(py);
        long client = analytics.clientId();

        // Families where Strides sells anything in the period.
        Set<Long> stridesFamilies = new HashSet<>();
        for (Row r : cube.annual(f, Dim.FAMILY, Dim.CORPORATION)) {
            if (r.id(Dim.CORPORATION) == client && r.sales(y) > 0) stridesFamilies.add(r.id(Dim.FAMILY));
        }

        record Acc(Long familyId, String family, String form, String strength, Map<String, double[]> byCorp) {
        }
        Map<String, Acc> groups = new LinkedHashMap<>();
        for (Row r : cube.annual(f, Dim.FAMILY, Dim.FORM, Dim.STRENGTH, Dim.CORPORATION)) {
            String key = r.id(Dim.FAMILY) + "|" + r.label(Dim.FORM) + "|" + r.label(Dim.STRENGTH);
            Acc a = groups.computeIfAbsent(key, k -> new Acc(r.id(Dim.FAMILY), r.label(Dim.FAMILY), r.label(Dim.FORM),
                    r.label(Dim.STRENGTH), new HashMap<>()));
            double[] v = a.byCorp().computeIfAbsent(r.label(Dim.CORPORATION) + "\u0001" + r.id(Dim.CORPORATION), k -> new double[3]);
            v[0] += r.sales(y);
            v[1] += comparable ? r.sales(py) : 0;
            v[2] += r.units(y);
        }

        Map<String, String[]> packs = packsAndNdcs(f, y);
        List<GapRow> rows = new ArrayList<>();
        for (Map.Entry<String, Acc> e : groups.entrySet()) {
            Acc a = e.getValue();
            double market = 0, marketPrev = 0, units = 0, strides = 0, stridesPrev = 0, top = 0;
            int suppliers = 0;
            String leader = null;
            for (Map.Entry<String, double[]> c : a.byCorp().entrySet()) {
                double[] v = c.getValue();
                market += v[0];
                marketPrev += v[1];
                units += v[2];
                long corpId = Long.parseLong(c.getKey().substring(c.getKey().indexOf('\u0001') + 1));
                if (corpId == client) {
                    strides += v[0];
                    stridesPrev += v[1];
                }
                if (v[0] > 0) suppliers++;
                if (v[0] > top) {
                    top = v[0];
                    leader = c.getKey().substring(0, c.getKey().indexOf('\u0001'));
                }
            }
            if (market <= 0 || strides > 0) continue;
            boolean inMolecule = stridesFamilies.contains(a.familyId());
            String[] pk = packs.getOrDefault(e.getKey(), new String[]{"", "0"});
            pk[0] = sortPacks(pk[0]);
            rows.add(new GapRow(e.getKey(), a.familyId(), a.family(), a.form(), a.strength(),
                    inMolecule ? "MISSING_STRENGTH" : "MOLECULE_NOT_SOLD", inMolecule, stridesPrev > 0,
                    market, marketPrev, comparable ? AnalyticsService.pct(market, marketPrev) : null, units, suppliers,
                    leader, AnalyticsService.share(top, market), pk[0], Integer.parseInt(pk[1])));
        }
        rows.sort(Comparator.comparingDouble(GapRow::marketSales).reversed());

        double total = rows.stream().mapToDouble(GapRow::marketSales).sum();
        double inMol = rows.stream().filter(GapRow::stridesInMolecule).mapToDouble(GapRow::marketSales).sum();
        Map<String, Object> kpis = new LinkedHashMap<>();
        kpis.put("skus", rows.size());
        kpis.put("marketSales", total);
        kpis.put("inStridesMolecules", rows.stream().filter(GapRow::stridesInMolecule).count());
        kpis.put("inStridesMoleculesSales", inMol);
        kpis.put("moleculesNotSold", rows.stream().filter(r -> !r.stridesInMolecule()).map(GapRow::familyId).distinct().count());
        kpis.put("moleculesNotSoldSales", total - inMol);
        kpis.put("soldBefore", rows.stream().filter(GapRow::stridesSoldBefore).count());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("year", y);
        out.put("periodLabel", analytics.periodName(y));
        out.put("comparable", comparable);
        out.put("previousLabel", analytics.periodName(py));
        out.put("kpis", kpis);
        out.put("rows", rows);
        return out;
    }

    /** "100, 1000, 15, 30" -> "15, 30, 100, 1000" (numeric order, text last). */
    private static String sortPacks(String packs) {
        if (packs == null || packs.isBlank()) return "";
        return java.util.Arrays.stream(packs.split(", ")).sorted(Comparator.comparingDouble(NoPresenceService::packNum)
                .thenComparing(Comparator.naturalOrder())).collect(java.util.stream.Collectors.joining(", "));
    }

    private static double packNum(String p) {
        try {
            return Double.parseDouble(p.contains(" x ") ? p.substring(p.lastIndexOf(' ') + 1) : p);
        } catch (NumberFormatException e) {
            return Double.MAX_VALUE;
        }
    }

    /** Pack sizes and NDC count with sales in the period, per family | form | strength. */
    private Map<String, String[]> packsAndNdcs(MarketFilter f, int y) {
        SqlWhere w = cube.where(f);
        MapSqlParameterSource p = w.params();
        p.addValue("yr", y);
        String sql = """
                SELECT r.product_family_id AS fam, d_df.name AS form, COALESCE(s.strength, '') AS strength,
                       string_agg(DISTINCT (CASE WHEN s.pack_size = 1 THEN '' ELSE s.pack_size::text || ' x ' END)
                           || trim(trailing '.' from trim(trailing '0' from s.pack_quantity::text)), ', ') AS packs,
                       COUNT(DISTINCT s.ndc_code) AS ndcs
                FROM mkt_record r JOIN mkt_annual_value v ON v.record_id = r.id AND v.mat_year = :yr AND v.sales_usd > 0
                JOIN md_sku s ON s.id = r.sku_id JOIN lkp_dosage_form d_df ON d_df.id = r.dosage_form_id
                """ + w.sql() + " GROUP BY 1, 2, 3";
        Map<String, String[]> out = new HashMap<>();
        jdbc.query(sql, p, rs -> {
            out.put(rs.getLong("fam") + "|" + rs.getString("form") + "|" + rs.getString("strength"),
                    new String[]{rs.getString("packs"), String.valueOf(rs.getInt("ndcs"))});
        });
        return out;
    }
}
