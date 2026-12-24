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
import java.util.function.Function;

/**
 * Product hierarchy for the Competitor tab, following Strides' Power BI definitions:
 * <ul>
 *   <li>Dosage = the dosage form (NFC123 / Form TLC3), id from lkp_dosage_form</li>
 *   <li>Product = molecule (Combined Salt, id from md_salt) + dosage form</li>
 *   <li>Variant = product + strength + size, where size is "Pack Size-Pack Quantity" (e.g. 1-100)</li>
 *   <li>SKU = one company's NDC for a variant</li>
 * </ul>
 * The top level stays the app's molecule (Combined Molecule, md_product_family) so it matches the other tabs; products
 * sit under it. Keys are composites of existing ids and source values: no new identifiers are stored and the SKU master
 * is only read. Set {@link #PRODUCT_BY_SALT} to false to define products by Combined Molecule + form instead.
 */
@Service
@RequiredArgsConstructor
public class CompetitorProductService {

    /** true: product = Combined Salt + dosage form (the Power BI definition); false: Combined Molecule + dosage form. */
    static final boolean PRODUCT_BY_SALT = false;

    private final MarketCube cube;
    private final AnalyticsService analytics;
    private final NamedParameterJdbcTemplate jdbc;
    private final ProductVariantRegistry registry;
    private final BatchContext batches;

    public record Sku(long skuId, String variantKey, String productKey, String ndc, String ndcLabel, String packDesc, long corpId,
                      String corp, boolean client, double sales, double salesPrev, double units, double unitsPrev) {
    }

    /** One product (salt + form) or one variant (product + strength + size); level = PRODUCT or VARIANT. */
    public record Group(Long id, String key, String level, long familyId, String molecule, Long saltId, String salt, long formId, String form,
                        String strength, String size, String name,
                        double market, double marketPrev, Double growthPct, double units, double unitsPrev, Double volumeGrowthPct,
                        double strides, double stridesPrev, double stridesUnits, Double sharePct, Double sharePrevPct,
                        Integer stridesRank, int companies, int skus, int variants, String leader, Double leaderSharePct,
                        Double score, OpportunityScore.Result breakdown) {
    }

    public record Molecule(long id, String name, double market, double marketPrev, Double growthPct, double units,
                           double strides, Double sharePct, Integer stridesRank, int companies, int products, int variants,
                           double score, OpportunityScore.Result breakdown) {
    }

    private record SkuAttr(String ndc, String ndcLabel, String packDesc, String strength, String size, long saltId, String salt,
                           int packSize, BigDecimal packQuantity) {
    }

    private static final class Acc {
        final String key;
        final long fam;
        final Long saltId;
        final String salt;
        final long formId;
        final String form;
        final String strength;
        final String size;
        Long id;
        final double[] t = new double[4];
        final Map<Long, double[]> corp = new HashMap<>();
        final Map<Long, String> names = new HashMap<>();
        final Set<String> variants = new HashSet<>();
        int skus;

        Acc(String key, long fam, Long saltId, String salt, long formId, String form, String strength, String size) {
            this.key = key;
            this.fam = fam;
            this.saltId = saltId;
            this.salt = salt;
            this.formId = formId;
            this.form = form;
            this.strength = strength;
            this.size = size;
        }

        void add(Sku s) {
            t[0] += s.sales();
            t[1] += s.salesPrev();
            t[2] += s.units();
            t[3] += s.unitsPrev();
            double[] c = corp.computeIfAbsent(s.corpId(), k -> new double[3]);
            c[0] += s.sales();
            c[1] += s.salesPrev();
            c[2] += s.units();
            names.put(s.corpId(), s.corp());
            if (s.sales() > 0) {
                skus++;
                variants.add(s.variantKey());
            }
        }
    }

    public Map<String, Object> products(MarketFilter f) {
        int y = analytics.year(f);
        int py = y - 1;
        boolean comparable = analytics.years().contains(py);
        long client = analytics.clientId();

        List<Row> rows = cube.annual(f, Dim.FAMILY, Dim.FORM, Dim.SKU, Dim.CORPORATION);
        Set<Long> skuIds = new HashSet<>();
        Map<Long, String> famNames = new HashMap<>();
        for (Row r : rows) {
            skuIds.add(r.id(Dim.SKU));
            famNames.put(r.id(Dim.FAMILY), r.label(Dim.FAMILY));
        }
        Map<Long, SkuAttr> attrs = skuAttributes(skuIds);

        // ---- SKU rows: one per SKU and company, tagged with their product and variant keys
        Map<String, Sku> skus = new LinkedHashMap<>();
        Map<String, Acc> products = new LinkedHashMap<>();
        Map<String, Acc> variants = new LinkedHashMap<>();
        Map<String, SkuAttr> variantAttr = new HashMap<>();
        // Every strength value of each molecule exactly as stored (N/A included), with or without sales in the period.
        Map<String, Map<String, Object>> strengths = new LinkedHashMap<>();
        Map<String, Set<String>> strengthForms = new HashMap<>();
        Map<String, Set<Long>> strengthSkus = new HashMap<>();
        for (Row r : rows) {
            SkuAttr a0 = attrs.get(r.id(Dim.SKU));
            if (a0 == null) continue;
            String sk = r.id(Dim.FAMILY) + "|" + a0.strength();
            Map<String, Object> m = strengths.computeIfAbsent(sk, k -> {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("familyId", r.id(Dim.FAMILY));
                x.put("strength", a0.strength());
                x.put("sales", 0.0); x.put("salesPrev", 0.0); x.put("units", 0.0); x.put("unitsPrev", 0.0); x.put("strides", 0.0);
                return x;
            });
            m.merge("sales", r.sales(y), (o, n) -> (double) o + (double) n);
            m.merge("salesPrev", comparable ? r.sales(py) : 0.0, (o, n) -> (double) o + (double) n);
            m.merge("units", r.units(y), (o, n) -> (double) o + (double) n);
            m.merge("unitsPrev", comparable ? r.units(py) : 0.0, (o, n) -> (double) o + (double) n);
            if (r.id(Dim.CORPORATION) == client) m.merge("strides", r.sales(y), (o, n) -> (double) o + (double) n);
            strengthForms.computeIfAbsent(sk, k -> new java.util.TreeSet<>()).add(r.label(Dim.FORM));
            strengthSkus.computeIfAbsent(sk, k -> new HashSet<>()).add(r.id(Dim.SKU));
        }
        strengths.forEach((k, m) -> {
            m.put("forms", new ArrayList<>(strengthForms.get(k)));
            m.put("skus", strengthSkus.get(k).size());
        });

        for (Row r : rows) {
            double s = r.sales(y), sp = comparable ? r.sales(py) : 0;
            if (s == 0 && sp == 0) continue;
            SkuAttr a = attrs.get(r.id(Dim.SKU));
            if (a == null) continue;
            long fam = r.id(Dim.FAMILY), formId = r.id(Dim.FORM);
            Long saltId = PRODUCT_BY_SALT ? a.saltId() : null;
            String pkey = fam + "|" + (PRODUCT_BY_SALT ? "s" + a.saltId() : "m") + "-f" + formId;
            String vkey = pkey + "|" + a.strength() + "|" + a.size();
            products.computeIfAbsent(pkey, k -> new Acc(k, fam, saltId, PRODUCT_BY_SALT ? a.salt() : null, formId, r.label(Dim.FORM), null, null));
            variantAttr.putIfAbsent(vkey, a);
            variants.computeIfAbsent(vkey, k -> new Acc(k, fam, saltId, PRODUCT_BY_SALT ? a.salt() : null, formId, r.label(Dim.FORM), a.strength(), a.size()));
            String k = r.id(Dim.SKU) + "|" + r.id(Dim.CORPORATION) + "|" + vkey;
            Sku prev = skus.get(k);
            double u = r.units(y), up = comparable ? r.units(py) : 0;
            skus.put(k, prev == null
                    ? new Sku(r.id(Dim.SKU), vkey, pkey, a.ndc(), a.ndcLabel(), a.packDesc(), r.id(Dim.CORPORATION), r.label(Dim.CORPORATION),
                    r.id(Dim.CORPORATION) == client, s, sp, u, up)
                    : new Sku(prev.skuId(), vkey, pkey, prev.ndc(), prev.ndcLabel(), prev.packDesc(), prev.corpId(), prev.corp(), prev.client(),
                    prev.sales() + s, prev.salesPrev() + sp, prev.units() + u, prev.unitsPrev() + up));
        }
        // Stored ids (US rule: products by Combined Molecule + form). Products/variants not yet registered show no id.
        if (!PRODUCT_BY_SALT) {
            Map<String, Long> pids = registry.productIds();
            Map<String, Long> vids = registry.variantIds();
            for (Acc a : products.values()) a.id = pids.get(a.fam + "|" + a.formId);
            for (Map.Entry<String, Acc> e : variants.entrySet()) {
                Acc a = e.getValue();
                Long pid = pids.get(a.fam + "|" + a.formId);
                SkuAttr sa = variantAttr.get(e.getKey());
                if (pid != null && sa != null) a.id = vids.get(ProductVariantRegistry.variantKey(pid, sa.strength(), sa.packSize(), sa.packQuantity()));
            }
        }
        for (Sku s : skus.values()) {
            products.get(s.productKey()).add(s);
            variants.get(s.variantKey()).add(s);
        }

        // Several salts under one molecule: name the product by salt and form so they can be told apart.
        Map<Long, Set<Long>> saltsPerFamily = new HashMap<>();
        for (Acc a : products.values()) if (a.saltId != null && a.t[0] > 0) saltsPerFamily.computeIfAbsent(a.fam, x -> new HashSet<>()).add(a.saltId);
        Function<Acc, String> productName = a -> a.salt != null && saltsPerFamily.getOrDefault(a.fam, Set.of()).size() > 1
                ? a.salt + " · " + a.form : a.form;

        List<Group> productRows = groups(products, "PRODUCT", famNames, client, comparable, productName);
        List<Group> variantRows = groups(variants, "VARIANT", famNames, client, comparable,
                a -> (a.strength.isEmpty() ? "(no strength)" : a.strength) + " - " + a.size);

        // ---- Molecules: the portfolio rows, so the molecule score is identical to the Product portfolio page
        Map<Long, Integer> productCount = new HashMap<>(), variantCount = new HashMap<>();
        for (Group p : productRows) if (p.market() > 0) productCount.merge(p.familyId(), 1, Integer::sum);
        for (Group v : variantRows) if (v.market() > 0) variantCount.merge(v.familyId(), 1, Integer::sum);
        List<FamilyRow> portfolio = analytics.portfolio(f);
        List<OpportunityScore.Result> mScores = OpportunityScore.score(portfolio.stream()
                .map(r -> new OpportunityScore.Input(r.marketSales(), r.marketGrowthPct(), r.sharePct(), r.competitors())).toList());
        List<Molecule> molecules = new ArrayList<>();
        for (int i = 0; i < portfolio.size(); i++) {
            FamilyRow r = portfolio.get(i);
            molecules.add(new Molecule(r.id(), r.name(), r.marketSales(), r.marketSalesPrev(), r.marketGrowthPct(), r.units(),
                    r.clientSales(), r.sharePct(), r.clientRank(), r.competitors(), productCount.getOrDefault(r.id(), 0),
                    variantCount.getOrDefault(r.id(), 0), r.opportunityScore(), mScores.get(i)));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("periodLabel", analytics.periodName(y));
        out.put("previousLabel", analytics.periodName(py));
        out.put("comparable", comparable);
        out.put("scoreMethod", OpportunityScore.METHOD);
        out.put("productBasis", PRODUCT_BY_SALT ? "Combined Salt + dosage form" : "Combined Molecule + dosage form");
        out.put("hierarchy", List.of("Molecule", "Product (molecule + dosage form)", "Strength", "Variant (product + strength + size)", "SKU"));
        out.put("molecules", molecules);
        out.put("products", productRows);
        out.put("variants", variantRows);
        out.put("skus", new ArrayList<>(skus.values()));
        out.put("strengths", new ArrayList<>(strengths.values()));
        return out;
    }

    /** Totals, Strides position and opportunity score (scored among groups of the same level) for each group. */
    private List<Group> groups(Map<String, Acc> accs, String level, Map<Long, String> famNames, long client, boolean comparable,
                               Function<Acc, String> name) {
        List<Acc> scored = accs.values().stream().filter(a -> a.t[0] > 0).toList();
        List<OpportunityScore.Result> scores = OpportunityScore.score(scored.stream().map(a -> {
            double[] c = a.corp.get(client);
            return new OpportunityScore.Input(a.t[0], comparable ? AnalyticsService.pct(a.t[0], a.t[1]) : null,
                    AnalyticsService.share(c == null ? 0 : c[0], a.t[0]), (int) a.corp.values().stream().filter(v -> v[0] > 0).count());
        }).toList());
        Map<Acc, OpportunityScore.Result> scoreOf = new java.util.IdentityHashMap<>();
        for (int i = 0; i < scored.size(); i++) scoreOf.put(scored.get(i), scores.get(i));

        List<Group> out = new ArrayList<>();
        for (Acc a : accs.values()) {
            double[] c = a.corp.getOrDefault(client, new double[3]);
            List<Map.Entry<Long, double[]>> ranked = a.corp.entrySet().stream().filter(x -> x.getValue()[0] > 0)
                    .sorted(Comparator.comparingDouble((Map.Entry<Long, double[]> x) -> -x.getValue()[0])).toList();
            Integer rank = null;
            for (int i = 0; i < ranked.size(); i++) if (ranked.get(i).getKey() == client) rank = i + 1;
            OpportunityScore.Result sc = scoreOf.get(a);
            out.add(new Group(a.id, a.key, level, a.fam, famNames.get(a.fam), a.saltId, a.salt, a.formId, a.form, a.strength, a.size, name.apply(a),
                    a.t[0], a.t[1], comparable ? AnalyticsService.pct(a.t[0], a.t[1]) : null, a.t[2], a.t[3],
                    comparable ? AnalyticsService.pct(a.t[2], a.t[3]) : null, c[0], c[1], c[2],
                    AnalyticsService.share(c[0], a.t[0]), comparable ? AnalyticsService.share(c[1], a.t[1]) : null, rank,
                    ranked.size(), a.skus, a.variants.size(), ranked.isEmpty() ? null : a.names.get(ranked.get(0).getKey()),
                    ranked.isEmpty() ? null : AnalyticsService.share(ranked.get(0).getValue()[0], a.t[0]),
                    sc == null ? null : sc.score(), sc));
        }
        out.sort(Comparator.comparingDouble(Group::market).reversed());
        return out;
    }

    private Map<Long, SkuAttr> skuAttributes(Set<Long> ids) {
        Map<Long, SkuAttr> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        jdbc.query("""
                SELECT s.id, s.ndc_code, s.ndc_label, s.pack_desc,
                       COALESCE(CASE WHEN a.sku_id IS NULL THEN s.strength ELSE a.strength END, '') AS strength,
                       COALESCE(a.pack_size, s.pack_size) AS pack_size, COALESCE(a.pack_quantity, s.pack_quantity) AS pack_quantity,
                       s.salt_id, sa.name AS salt
                FROM md_sku s JOIN md_salt sa ON sa.id = s.salt_id
                LEFT JOIN mkt_sku_batch_attr a ON a.sku_id = s.id AND a.batch_id = :batch
                WHERE s.id IN (:ids)""",
                new MapSqlParameterSource("ids", ids).addValue("batch", batches.current()), rs -> {
                    BigDecimal q = rs.getBigDecimal("pack_quantity");
                    out.put(rs.getLong("id"), new SkuAttr(rs.getString("ndc_code"), rs.getString("ndc_label"), rs.getString("pack_desc"),
                            rs.getString("strength"), packCode(rs.getInt("pack_size"), q), rs.getLong("salt_id"), rs.getString("salt"),
                            rs.getInt("pack_size"), q));
                });
        return out;
    }

    /** Source convention: Pack Size and Pack Quantity joined with a hyphen, e.g. 1 and 100 give "1-100". */
    static String packCode(int packSize, BigDecimal packQuantity) {
        return packSize + "-" + (packQuantity == null ? "" : packQuantity.stripTrailingZeros().toPlainString());
    }
}
