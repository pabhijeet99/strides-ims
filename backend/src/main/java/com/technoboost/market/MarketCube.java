package com.technoboost.market;

import com.technoboost.common.SqlWhere;
import com.technoboost.system.DataScopeService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Small OLAP-style aggregation engine over the current dataset. Every query is
 * restricted to the published batch and to the caller's data scope, so all
 * consumers (dashboards, reports, exports, AI) share the same access rules.
 */
@Component
@RequiredArgsConstructor
public class MarketCube {

    public enum Dim {
        FAMILY("r.product_family_id", "md_product_family d_f ON d_f.id = r.product_family_id", "d_f.name"),
        CORPORATION("r.corporation_id", "md_corporation d_c ON d_c.id = r.corporation_id", "d_c.name"),
        MANUFACTURER("r.manufacturer_id", "md_manufacturer d_m ON d_m.id = r.manufacturer_id", "d_m.name"),
        CHANNEL("r.channel_id", "lkp_channel d_ch ON d_ch.id = r.channel_id", "d_ch.name"),
        SUPER_CHANNEL("r.super_channel_id", "lkp_super_channel d_sc ON d_sc.id = r.super_channel_id", "d_sc.name"),
        FORM("r.dosage_form_id", "lkp_dosage_form d_df ON d_df.id = r.dosage_form_id", "d_df.name"),
        MOLECULE("r.molecule_id", "md_molecule d_mo ON d_mo.id = r.molecule_id", "d_mo.name"),
        MARKET_TYPE("hashtext(r.market_type)::bigint", null, "r.market_type"),
        SKU("r.sku_id", "md_sku d_s ON d_s.id = r.sku_id", "d_s.ndc_label || ' · ' || d_s.pack_desc"),
        STRENGTH("hashtext(COALESCE(d_st.strength, ''))::bigint", "md_sku d_st ON d_st.id = r.sku_id", "COALESCE(d_st.strength, '')");

        final String idExpr;
        final String join;
        final String labelExpr;

        Dim(String idExpr, String join, String labelExpr) {
            this.idExpr = idExpr;
            this.join = join;
            this.labelExpr = labelExpr;
        }
    }

    /** sales, units, eaches */
    public static final class Measures {
        public double sales;
        public double units;
        public double eaches;

        void add(double s, double u, double e) {
            sales += s;
            units += u;
            eaches += e;
        }
    }

    public static final class Row {
        public final Map<Dim, Long> ids = new EnumMap<>(Dim.class);
        public final Map<Dim, String> labels = new EnumMap<>(Dim.class);
        public final Map<Integer, Measures> years = new TreeMap<>();
        public final Map<LocalDate, Measures> months = new TreeMap<>();

        public double sales(int year) {
            Measures m = years.get(year);
            return m == null ? 0 : m.sales;
        }

        public double units(int year) {
            Measures m = years.get(year);
            return m == null ? 0 : m.units;
        }

        public double monthSales(LocalDate month) {
            Measures m = months.get(month);
            return m == null ? 0 : m.sales;
        }

        public Long id(Dim d) {
            return ids.get(d);
        }

        public String label(Dim d) {
            return labels.get(d);
        }
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final BatchContext batchContext;
    private final DataScopeService scopeService;

    /** Annual (MAT) aggregation grouped by the given dimensions. Year in the filter is ignored: all years are returned. */
    public List<Row> annual(MarketFilter filter, Dim... dims) {
        return query(filter, false, dims);
    }

    /** Monthly aggregation grouped by the given dimensions. */
    public List<Row> monthly(MarketFilter filter, Dim... dims) {
        return query(filter, true, dims);
    }

    /** Builds the WHERE clause for the current batch, the filter and the caller's data scope. */
    public SqlWhere where(MarketFilter f) {
        SqlWhere w = new SqlWhere().add("r.batch_id = :batch").param("batch", batchContext.current());
        if (f == null) f = MarketFilter.none();
        List<Long> families = effectiveFamilies(f.familyIds());
        if (families != null) {
            w.in("r.product_family_id", "fam", families.isEmpty() ? List.of(-1L) : families);
        }
        w.eq("r.corporation_id", "corp", f.corporationId())
                .eq("r.channel_id", "ch", f.channelId())
                .eq("r.super_channel_id", "sch", f.superChannelId())
                .eq("r.dosage_form_id", "form", f.formId())
                .eq("r.market_type", "mt", f.marketType())
                .eq("r.molecule_id", "mol", f.moleculeId());
        return w;
    }

    /** Intersection of requested families with the user's data scope; null = unrestricted. */
    public List<Long> effectiveFamilies(List<Long> requested) {
        Set<Long> scope = scopeService.currentScope();
        if (scope == null) return requested == null || requested.isEmpty() ? null : requested;
        if (requested == null || requested.isEmpty()) return new ArrayList<>(scope);
        Set<Long> s = new HashSet<>(requested);
        s.retainAll(scope);
        return new ArrayList<>(s);
    }

    private List<Row> query(MarketFilter filter, boolean monthly, Dim... dims) {
        SqlWhere w = where(filter);
        StringBuilder select = new StringBuilder();
        StringBuilder joins = new StringBuilder();
        StringBuilder group = new StringBuilder();
        for (int i = 0; i < dims.length; i++) {
            Dim d = dims[i];
            select.append(d.idExpr).append(" AS id").append(i).append(", ").append(d.labelExpr).append(" AS lb").append(i).append(", ");
            if (d.join != null) joins.append(" JOIN ").append(d.join);
            group.append(d.idExpr).append(", ").append(d.labelExpr).append(", ");
        }
        String valueTable = monthly ? "mkt_monthly_value v" : "mkt_annual_value v";
        String period = monthly ? "v.period_month" : "v.mat_year";
        String sql = "SELECT " + select + period + " AS p, COALESCE(SUM(v.sales_usd),0) AS s, COALESCE(SUM(v.units),0) AS u, "
                + "COALESCE(SUM(v.eaches),0) AS e FROM mkt_record r JOIN " + valueTable + " ON v.record_id = r.id" + joins
                + w.sql() + " GROUP BY " + group + period;
        MapSqlParameterSource params = w.params();
        // Same query on the same dataset gives the same rows: serve repeats from memory (cleared on publish and master data changes).
        StringBuilder key = new StringBuilder(sql);
        for (String n : new java.util.TreeSet<>(java.util.Arrays.asList(params.getParameterNames()))) key.append('\u0001').append(n).append('=').append(params.getValue(n));
        List<Row> cached = batchContext.cached(key.toString(), () -> load(sql, params, monthly, dims));
        return new ArrayList<>(cached);
    }

    private List<Row> load(String sql, MapSqlParameterSource params, boolean monthly, Dim... dims) {
        Map<String, Row> rows = new LinkedHashMap<>();
        jdbc.query(sql, params, rs -> {
            StringBuilder key = new StringBuilder();
            for (int i = 0; i < dims.length; i++) key.append(rs.getString("id" + i)).append('|').append(rs.getString("lb" + i)).append('|');
            Row row = rows.get(key.toString());
            if (row == null) {
                row = new Row();
                for (int i = 0; i < dims.length; i++) {
                    row.ids.put(dims[i], rs.getLong("id" + i));
                    row.labels.put(dims[i], rs.getString("lb" + i));
                }
                rows.put(key.toString(), row);
            }
            if (monthly) {
                row.months.computeIfAbsent(rs.getDate("p").toLocalDate(), k -> new Measures())
                        .add(rs.getDouble("s"), rs.getDouble("u"), rs.getDouble("e"));
            } else {
                row.years.computeIfAbsent(rs.getInt("p"), k -> new Measures())
                        .add(rs.getDouble("s"), rs.getDouble("u"), rs.getDouble("e"));
            }
        });
        return new ArrayList<>(rows.values());
    }
}
