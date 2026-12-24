package com.technoboost.market;

import com.technoboost.market.AnalyticsService.FamilyRow;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketCube.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Product hierarchy for the Competitor tab, following the source workbook and the SKU master:
 * Molecule (Combined Molecule) &gt; Strength &gt; Product/Form description (Form TLC3) &gt; Pack size
 * ("Pack Size-Pack Quantity", e.g. 1-100) &gt; SKU (the company's NDC label and pack description).
 * A product is one molecule + strength + form + pack size, comparable across companies; a SKU belongs to one company.
 * Molecule and form come from the market record (as everywhere else in the app); strength, pack and NDC come from
 * the SKU master. Nothing is renamed or reformatted except joining Pack Size and Pack Quantity with a hyphen.
 */
@Service
@RequiredArgsConstructor
public class CompetitorProductService {

    private final MarketCube cube;
    private final AnalyticsService analytics;
    private final NamedParameterJdbcTemplate jdbc;

    public record Sku(long skuId, String productKey, String ndc, String ndcLabel, String packDesc, long corpId, String corp,
                      boolean client, double sales, double salesPrev, double units, double unitsPrev) {
    }

    public record Product(String key, long familyId, String molecule, String strength, String form, String pack,
                          double market, double marketPrev, Double growthPct, double units, double unitsPrev,
                          Double volumeGrowthPct, double strides, double stridesPrev, double stridesUnits,
                          Double sharePct, Double sharePrevPct, Integer stridesRank, int companies, int skus,
                          String leader, Double leaderSharePct, Double score, OpportunityScore.Result breakdown) {
    }

    public record Molecule(long id, String name, double market, double marketPrev, Double growthPct, double units,
                           double strides, Double sharePct, Integer stridesRank, int companies, int products,
                           double score, OpportunityScore.Result breakdown) {
    }

    private record SkuAttr(String ndc, String ndcLabel, String packDesc, String strength, String pack) {
    }

    public Map<String, Object> products(MarketFilter f) {
        int y = analytics.year(f);
        int py = y - 1;
        boolean comparable = analytics.years().contains(py);
        long client = analytics.clientId();

        List<Row> rows = cube.annual(f, Dim.FAMILY, Dim.FORM, Dim.SKU, Dim.CORPORATION);
        Set<Long> skuIds = new HashSet<>();
        for (Row r : rows) skuIds.add(r.id(Dim.SKU));
        Map<Long, SkuAttr> attrs = skuAttributes(skuIds);

        // ---- SKUs (one per SKU and company; a SKU master row belongs to one labeler, but the record decides)
        Map<String, Sku> skus = new LinkedHashMap<>();
        for (Row r : rows) {
            double s = r.sales(y), sp = comparable ? r.sales(py) : 0;
            if (s == 0 && sp == 0) continue;
            SkuAttr a = attrs.get(r.id(Dim.SKU));
            if (a == null) continue;
            String pkey = r.id(Dim.FAMILY) + "|" + a.strength() + "|" + r.label(Dim.FORM) + "|" + a.pack();
            String k = r.id(Dim.SKU) + "|" + r.id(Dim.CORPORATION) + "|" + pkey;
            Sku prev = skus.get(k);
            double u = r.units(y), up = comparable ? r.units(py) : 0;
            skus.put(k, prev == null
                    ? new Sku(r.id(Dim.SKU), pkey, a.ndc(), a.ndcLabel(), a.packDesc(), r.id(Dim.CORPORATION), r.label(Dim.CORPORATION),
                    r.id(Dim.CORPORATION) == client, s, sp, u, up)
                    : new Sku(prev.skuId(), pkey, prev.ndc(), prev.ndcLabel(), prev.packDesc(), prev.corpId(), prev.corp(), prev.client(),
                    prev.sales() + s, prev.salesPrev() + sp, prev.units() + u, prev.unitsPrev() + up));
        }

        // ---- Products: aggregate SKUs, then score all products with the shared method
        record PAcc(long fam, String mol, String strength, String form, String pack, double[] t, Map<Long, double[]> corp,
                    Map<Long, String> names, int[] skuCount) {
        }
        Map<String, PAcc> pacc = new LinkedHashMap<>();
        Map<Long, String> famNames = new HashMap<>();
        for (Row r : rows) famNames.put(r.id(Dim.FAMILY), r.label(Dim.FAMILY));
        for (Sku s : skus.values()) {
            String[] p = s.productKey().split("\\|", -1);
            long fam = Long.parseLong(p[0]);
            PAcc a = pacc.computeIfAbsent(s.productKey(), k -> new PAcc(fam, famNames.get(fam), p[1], p[2], p[3],
                    new double[4], new HashMap<>(), new HashMap<>(), new int[1]));
            a.t()[0] += s.sales();
            a.t()[1] += s.salesPrev();
            a.t()[2] += s.units();
            a.t()[3] += s.unitsPrev();
            double[] c = a.corp().computeIfAbsent(s.corpId(), k -> new double[3]);
            c[0] += s.sales();
            c[1] += s.salesPrev();
            c[2] += s.units();
            a.names().put(s.corpId(), s.corp());
            if (s.sales() > 0) a.skuCount()[0]++;
        }
        List<PAcc> scored = pacc.values().stream().filter(a -> a.t()[0] > 0).toList();
        List<OpportunityScore.Result> pScores = OpportunityScore.score(scored.stream().map(a -> {
            double[] c = a.corp().get(client);
            Double share = AnalyticsService.share(c == null ? 0 : c[0], a.t()[0]);
            return new OpportunityScore.Input(a.t()[0], comparable ? AnalyticsService.pct(a.t()[0], a.t()[1]) : null, share,
                    (int) a.corp().values().stream().filter(v -> v[0] > 0).count());
        }).toList());
        Map<PAcc, OpportunityScore.Result> scoreOf = new java.util.IdentityHashMap<>();
        for (int i = 0; i < scored.size(); i++) scoreOf.put(scored.get(i), pScores.get(i));

        List<Product> products = new ArrayList<>();
        for (Map.Entry<String, PAcc> e : pacc.entrySet()) {
            PAcc a = e.getValue();
            double[] c = a.corp().getOrDefault(client, new double[3]);
            List<Map.Entry<Long, double[]>> ranked = a.corp().entrySet().stream().filter(x -> x.getValue()[0] > 0)
                    .sorted(Comparator.comparingDouble((Map.Entry<Long, double[]> x) -> -x.getValue()[0])).toList();
            Integer rank = null;
            for (int i = 0; i < ranked.size(); i++) if (ranked.get(i).getKey() == client) rank = i + 1;
            OpportunityScore.Result sc = scoreOf.get(a);
            products.add(new Product(e.getKey(), a.fam(), a.mol(), a.strength(), a.form(), a.pack(), a.t()[0], a.t()[1],
                    comparable ? AnalyticsService.pct(a.t()[0], a.t()[1]) : null, a.t()[2], a.t()[3],
                    comparable ? AnalyticsService.pct(a.t()[2], a.t()[3]) : null, c[0], c[1], c[2],
                    AnalyticsService.share(c[0], a.t()[0]), comparable ? AnalyticsService.share(c[1], a.t()[1]) : null, rank,
                    ranked.size(), a.skuCount()[0], ranked.isEmpty() ? null : a.names().get(ranked.get(0).getKey()),
                    ranked.isEmpty() ? null : AnalyticsService.share(ranked.get(0).getValue()[0], a.t()[0]),
                    sc == null ? null : sc.score(), sc));
        }
        products.sort(Comparator.comparingDouble(Product::market).reversed());

        // ---- Molecules: the portfolio rows, so the molecule score is identical to the Product portfolio page
        Map<Long, Integer> productCount = new HashMap<>();
        for (Product p : products) if (p.market() > 0) productCount.merge(p.familyId(), 1, Integer::sum);
        List<FamilyRow> portfolio = analytics.portfolio(f);
        List<OpportunityScore.Result> mScores = OpportunityScore.score(portfolio.stream()
                .map(r -> new OpportunityScore.Input(r.marketSales(), r.marketGrowthPct(), r.sharePct(), r.competitors())).toList());
        List<Molecule> molecules = new ArrayList<>();
        for (int i = 0; i < portfolio.size(); i++) {
            FamilyRow r = portfolio.get(i);
            molecules.add(new Molecule(r.id(), r.name(), r.marketSales(), r.marketSalesPrev(), r.marketGrowthPct(), r.units(),
                    r.clientSales(), r.sharePct(), r.clientRank(), r.competitors(), productCount.getOrDefault(r.id(), 0),
                    r.opportunityScore(), mScores.get(i)));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("periodLabel", analytics.periodName(y));
        out.put("previousLabel", analytics.periodName(py));
        out.put("comparable", comparable);
        out.put("scoreMethod", OpportunityScore.METHOD);
        out.put("hierarchy", List.of("Molecule", "Strength", "Product/Form description", "Pack size", "SKU"));
        out.put("molecules", molecules);
        out.put("products", products);
        out.put("skus", new ArrayList<>(skus.values()));
        return out;
    }

    private Map<Long, SkuAttr> skuAttributes(Set<Long> ids) {
        Map<Long, SkuAttr> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        jdbc.query("SELECT id, ndc_code, ndc_label, pack_desc, COALESCE(strength, '') AS strength, pack_size, pack_quantity FROM md_sku WHERE id IN (:ids)",
                new MapSqlParameterSource("ids", ids), rs -> {
                    BigDecimal q = rs.getBigDecimal("pack_quantity");
                    out.put(rs.getLong("id"), new SkuAttr(rs.getString("ndc_code"), rs.getString("ndc_label"), rs.getString("pack_desc"),
                            rs.getString("strength"), packCode(rs.getInt("pack_size"), q)));
                });
        return out;
    }

    /** Source convention: Pack Size and Pack Quantity joined with a hyphen, e.g. 1 and 100 give "1-100". */
    static String packCode(int packSize, BigDecimal packQuantity) {
        return packSize + "-" + (packQuantity == null ? "" : packQuantity.stripTrailingZeros().toPlainString());
    }
}
