package com.technoboost.market;

import com.technoboost.common.PageRequestParams;
import com.technoboost.common.SqlWhere;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Market Explorer: the full record-level grid (one row per SKU × channel, the
 * workbook's grain) with search, multi-column filters, sorting and paging.
 */
@Service
@RequiredArgsConstructor
public class ExplorerService {

    private final NamedParameterJdbcTemplate jdbc;
    private final MarketCube cube;
    private final BatchContext batch;

    public record ExplorerQuery(MarketFilter filter, String q, String lifecycle, String dqFlag, Long manufacturerId,
                                Boolean clientOnly, Double minSales) {
    }

    private static final Map<String, String> SORTS = Map.ofEntries(
            Map.entry("family", "pf.name"), Map.entry("molecule", "mo.name"), Map.entry("corporation", "c.name"),
            Map.entry("manufacturer", "mf.name"), Map.entry("channel", "ch.name"), Map.entry("superChannel", "sc.name"),
            Map.entry("form", "df.name"), Map.entry("ndc", "s.ndc_label"), Map.entry("pack", "s.pack_desc"),
            Map.entry("product", "p.name"), Map.entry("marketType", "r.market_type"),
            Map.entry("lifecycle", "r.lifecycle_status"), Map.entry("rowNo", "r.source_row_no"));

    private static final String FROM = """
             FROM mkt_record r
             JOIN md_sku s ON s.id = r.sku_id
             JOIN md_product p ON p.id = s.product_id
             JOIN md_product_group pg ON pg.id = p.product_group_id
             JOIN md_salt sa ON sa.id = s.salt_id
             JOIN md_product_family pf ON pf.id = r.product_family_id
             JOIN md_molecule mo ON mo.id = r.molecule_id
             JOIN md_corporation c ON c.id = r.corporation_id
             JOIN md_manufacturer mf ON mf.id = r.manufacturer_id
             JOIN lkp_channel ch ON ch.id = r.channel_id
             JOIN lkp_super_channel sc ON sc.id = r.super_channel_id
             JOIN lkp_dosage_form df ON df.id = r.dosage_form_id
            """;

    private String valuesJoin(List<Integer> years) {
        StringBuilder sb = new StringBuilder(" LEFT JOIN (SELECT a.record_id");
        for (int y : years) {
            sb.append(", SUM(a.sales_usd) FILTER (WHERE a.mat_year = ").append(y).append(") AS s").append(y)
              .append(", SUM(a.units) FILTER (WHERE a.mat_year = ").append(y).append(") AS u").append(y);
        }
        sb.append(" FROM mkt_annual_value a GROUP BY a.record_id) v ON v.record_id = r.id ");
        return sb.toString();
    }

    private SqlWhere where(ExplorerQuery q, int year) {
        SqlWhere w = cube.where(q.filter());
        w.ilike("pf.name || ' ' || mo.name || ' ' || c.name || ' ' || mf.name || ' ' || s.ndc_label || ' ' || p.name || ' ' || pg.name",
                "q", q.q());
        w.eq("r.lifecycle_status", "lc", q.lifecycle());
        w.eq("r.manufacturer_id", "mfid", q.manufacturerId());
        if (q.dqFlag() != null && !q.dqFlag().isBlank()) {
            if ("ANY".equals(q.dqFlag())) w.add("r.dq_flags IS NOT NULL");
            else w.ilike("COALESCE(r.dq_flags,'')", "dq", q.dqFlag());
        }
        if (Boolean.TRUE.equals(q.clientOnly())) w.eq("r.corporation_id", "cl", batch.clientCorporationId());
        if (q.minSales() != null) {
            w.add("COALESCE(v.s" + year + ",0) >= :minSales").param("minSales", q.minSales());
        }
        return w;
    }

    public PagedResponse<Map<String, Object>> search(ExplorerQuery q, PageRequestParams p) {
        List<Integer> years = batch.years(batch.current());
        int year = q.filter().year() != null && years.contains(q.filter().year()) ? q.filter().year() : years.get(years.size() - 1);
        SqlWhere w = where(q, year);
        String join = valuesJoin(years);
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM + join + w.sql(), w.params(), Long.class);
        String sortCol;
        if (p.sort() != null && p.sort().matches("^(sales|units)\\d{4}$")) {
            int sy = Integer.parseInt(p.sort().substring(p.sort().length() - 4));
            sortCol = years.contains(sy) ? "COALESCE(v." + (p.sort().startsWith("sales") ? "s" : "u") + sy + ",0)" : "r.source_row_no";
        } else {
            sortCol = SORTS.getOrDefault(p.sort() == null ? "" : p.sort(), "COALESCE(v.s" + year + ",0)");
        }
        boolean desc = p.sort() == null || p.desc();
        w.param("lim", p.size()).param("off", p.offset());
        StringBuilder sel = new StringBuilder("""
                SELECT r.id, r.source_row_no AS "rowNo", pf.name AS family, mo.name AS molecule, sa.name AS salt, df.name AS form,
                  sc.name AS "superChannel", ch.name AS channel, c.name AS corporation, c.is_client AS client, mf.name AS manufacturer,
                  s.strength, s.pack_size AS "packSize", s.pack_quantity AS "packQuantity", s.pack_desc AS pack, pg.name AS "productGroup",
                  p.name AS product, r.market_type AS "marketType", s.rx_status AS "rxStatus", s.ndc_label AS ndc,
                  r.lifecycle_status AS lifecycle, r.dq_flags AS "dqFlags", r.mapping_key AS "mappingKey" """);
        for (int y : years) sel.append(", v.s").append(y).append(" AS sales").append(y).append(", v.u").append(y).append(" AS units").append(y);
        List<Map<String, Object>> rows = jdbc.queryForList(sel + FROM + join + w.sql()
                + " ORDER BY " + sortCol + (desc ? " DESC" : " ASC") + " NULLS LAST, r.id LIMIT :lim OFFSET :off", w.params());
        long t = total == null ? 0 : total;
        int pages = (int) Math.ceil(t / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), t, pages, p.page() + 1 >= pages);
    }

    /** Unpaged rows for Excel export (capped). */
    public List<Map<String, Object>> exportRows(ExplorerQuery q, int max) {
        return search(q, new PageRequestParams(0, max, null, true)).content();
    }

    public Map<String, Object> record(long id) {
        SqlWhere w = cube.where(MarketFilter.none()).add("r.id = :rid").param("rid", id);
        List<Map<String, Object>> r = jdbc.queryForList("""
                SELECT r.id, r.batch_id AS "batchId", r.source_row_no AS "rowNo", pf.name AS family, pf.id AS "familyId", mo.name AS molecule,
                  sa.name AS salt, df.name AS form, sc.name AS "superChannel", ch.name AS channel, c.name AS corporation, c.id AS "corporationId",
                  c.is_client AS client, mf.name AS manufacturer, s.strength, s.pack_size AS "packSize", s.pack_quantity AS "packQuantity",
                  s.pack_desc AS pack, pg.name AS "productGroup", p.name AS product, p.launch_month AS "launchMonth", p.labeler_code AS "labelerCode",
                  r.market_type AS "marketType", s.rx_status AS "rxStatus", s.ndc_label AS ndc, s.ndc_code AS "ndcCode",
                  r.lifecycle_status AS lifecycle, r.dq_flags AS "dqFlags", r.mapping_key AS "mappingKey", r.mapping_derived AS "mappingDerived"
                """ + FROM + w.sql(), w.params());
        if (r.isEmpty()) throw new ResourceNotFoundException("Market record", "id", id);
        Map<String, Object> out = new LinkedHashMap<>(r.get(0));
        out.put("annual", jdbc.queryForList("SELECT mat_year AS year, sales_usd AS sales, units, eaches FROM mkt_annual_value WHERE record_id = :id ORDER BY mat_year",
                Map.of("id", id)));
        out.put("monthly", jdbc.queryForList("SELECT to_char(period_month,'YYYY-MM') AS period, sales_usd AS sales, units, eaches FROM mkt_monthly_value WHERE record_id = :id ORDER BY period_month",
                Map.of("id", id)));
        out.put("issues", jdbc.queryForList("""
                SELECT severity, rule_code AS "ruleCode", field_name AS "fieldName", message FROM imp_issue
                WHERE batch_id = :b AND row_no = :row ORDER BY severity""", Map.of("b", out.get("batchId"), "row", out.get("rowNo"))));
        return out;
    }

    public List<String> columns() {
        List<String> cols = new ArrayList<>(List.of("rowNo", "family", "molecule", "salt", "form", "superChannel", "channel",
                "corporation", "manufacturer", "strength", "packSize", "packQuantity", "pack", "productGroup", "product",
                "marketType", "rxStatus", "ndc", "lifecycle", "dqFlags"));
        for (int y : batch.years(batch.current())) {
            cols.add("sales" + y);
            cols.add("units" + y);
        }
        return cols;
    }
}
