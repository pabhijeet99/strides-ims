package com.technoboost.market;

import com.technoboost.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Knows which import batch is the current (published) dataset and which MAT
 * years / months it covers. Cached; evicted whenever a batch is published.
 */
@Component
@RequiredArgsConstructor
public class BatchContext {

    private final JdbcTemplate jdbc;
    private volatile Long current;
    private final Map<Long, List<Integer>> years = new ConcurrentHashMap<>();
    private final Map<Long, List<LocalDate>> months = new ConcurrentHashMap<>();
    private final Map<Long, Long> clientCorp = new ConcurrentHashMap<>();
    /** Results of market queries for the current dataset (see MarketCube); cleared with everything else on evict(). */
    private final Map<String, Object> queryCache = new ConcurrentHashMap<>();

    /** Cached result of a market query, keyed by its SQL and parameters. Cleared when a dataset is published or master data changes. */
    @SuppressWarnings("unchecked")
    public <T> T cached(String key, java.util.function.Supplier<T> load) {
        Object v = queryCache.get(key);
        if (v == null) {
            v = load.get();
            if (queryCache.size() > 2000) queryCache.clear();
            queryCache.put(key, v);
        }
        return (T) v;
    }

    public Long currentOrNull() {
        Long c = current;
        if (c == null) {
            List<Long> ids = jdbc.queryForList("SELECT id FROM imp_batch WHERE status = 'PUBLISHED' AND is_deleted = FALSE", Long.class);
            c = ids.isEmpty() ? null : ids.get(0);
            current = c;
        }
        return c;
    }

    public long current() {
        Long c = currentOrNull();
        if (c == null) throw new BadRequestException("No published dataset yet. Import and approve a market data file first.");
        return c;
    }

    public List<Integer> years(long batchId) {
        return years.computeIfAbsent(batchId, b -> jdbc.queryForList(
                "SELECT DISTINCT a.mat_year FROM mkt_annual_value a JOIN mkt_record r ON r.id = a.record_id WHERE r.batch_id = ? ORDER BY 1",
                Integer.class, b));
    }

    public List<LocalDate> months(long batchId) {
        return months.computeIfAbsent(batchId, b -> jdbc.queryForList(
                "SELECT DISTINCT m.period_month FROM mkt_monthly_value m JOIN mkt_record r ON r.id = m.record_id WHERE r.batch_id = ? ORDER BY 1",
                java.sql.Date.class, b).stream().map(java.sql.Date::toLocalDate).toList());
    }

    public int latestYear(long batchId) {
        List<Integer> y = years(batchId);
        if (y.isEmpty()) throw new BadRequestException("The current dataset has no MAT values");
        return y.get(y.size() - 1);
    }

    /** Id of the corporation flagged as the client (Strides); -1 if none. */
    public long clientCorporationId() {
        return clientCorp.computeIfAbsent(0L, k -> {
            List<Long> ids = jdbc.queryForList("SELECT id FROM md_corporation WHERE is_client = TRUE AND is_deleted = FALSE ORDER BY id", Long.class);
            return ids.isEmpty() ? -1L : ids.get(0);
        });
    }

    public void evict() {
        current = null;
        years.clear();
        months.clear();
        clientCorp.clear();
        queryCache.clear();
    }
}
