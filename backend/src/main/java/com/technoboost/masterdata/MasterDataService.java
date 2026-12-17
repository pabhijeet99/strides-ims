package com.technoboost.masterdata;

import com.technoboost.common.CurrentUser;
import com.technoboost.common.PageRequestParams;
import com.technoboost.common.SqlWhere;
import com.technoboost.common.XlsxWriter;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ConflictException;
import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.imports.ExcelSheetReader;
import com.technoboost.market.BatchContext;
import com.technoboost.masterdata.MasterDataRegistry.Entity;
import com.technoboost.masterdata.MasterDataRegistry.Field;
import com.technoboost.masterdata.MasterDataRegistry.FieldType;
import com.technoboost.system.HistoryService;
import com.technoboost.workflow.ApprovalRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Metadata-driven CRUD for every master and lookup. Reads are direct; every
 * change (create, update, deactivate, delete, bulk upload) is submitted as a
 * maker-checker approval request and only applied when an approver signs it.
 */
@Service
@RequiredArgsConstructor
public class MasterDataService {

    private final NamedParameterJdbcTemplate jdbc;
    private final ApprovalRequestService approvals;
    private final HistoryService history;
    private final BatchContext batchContext;

    public record ChangeResult(long approvalRequestId, String message) {
    }

    public record BulkRow(int row, String action, Long id, Map<String, Object> values, List<String> errors) {
    }

    public record BulkPreview(String type, int rows, int creates, int updates, int unchanged, int invalid,
                              List<BulkRow> details, Long approvalRequestId) {
    }

    // ---------- metadata ----------

    public Entity entity(String type) {
        Entity e = MasterDataRegistry.get(type);
        if (e == null) throw new ResourceNotFoundException("Unknown master data type: " + type);
        return e;
    }

    public List<Map<String, Object>> catalogue() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Entity e : MasterDataRegistry.all().values()) {
            Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + e.table() + " WHERE is_deleted = FALSE",
                    Map.of(), Long.class);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", e.type());
            m.put("label", e.label());
            m.put("singular", e.singular());
            m.put("description", e.description());
            m.put("workbookColumn", e.workbookColumn());
            m.put("count", count);
            m.put("fields", e.fields());
            out.add(m);
        }
        return out;
    }

    private static String labelExpr(Entity e) {
        return "skus".equals(e.type()) ? "(t.ndc_label || ' · ' || t.pack_desc)" : "t.name";
    }

    private String selectSql(Entity e) {
        StringBuilder sb = new StringBuilder("SELECT t.id AS \"id\", ").append(labelExpr(e)).append(" AS \"label\"");
        for (Field f : e.fields()) {
            sb.append(", t.").append(f.column()).append(" AS \"").append(f.name()).append('"');
            if (f.type() == FieldType.FK) {
                Entity ref = entity(f.ref());
                sb.append(", (SELECT ").append(labelExpr(ref).replace("t.", "x.")).append(" FROM ").append(ref.table())
                        .append(" x WHERE x.id = t.").append(f.column()).append(") AS \"").append(f.name()).append("Label\"");
            }
        }
        sb.append(", t.version AS \"version\", t.created_by AS \"createdBy\", t.created_date AS \"createdAt\"")
                .append(", t.updated_by AS \"updatedBy\", t.last_modified_date AS \"updatedAt\"")
                .append(" FROM ").append(e.table()).append(" t");
        return sb.toString();
    }

    // ---------- reads ----------

    public PagedResponse<Map<String, Object>> list(String type, String q, Boolean active, Map<String, String> filters,
                                                   PageRequestParams p) {
        Entity e = entity(type);
        SqlWhere w = where(e, q, active, filters);
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM " + e.table() + " t" + w.sql(), w.params(), Long.class);
        String sortCol = "label";
        if (p.sort() != null) {
            if (p.sort().equals("id") || p.sort().equals("updatedAt") || p.sort().equals("label")) sortCol = p.sort();
            else for (Field f : e.fields()) if (f.name().equals(p.sort())) sortCol = f.name();
        }
        w.param("lim", p.size()).param("off", p.offset());
        List<Map<String, Object>> rows = jdbc.queryForList(selectSql(e) + w.sql() + " ORDER BY \"" + sortCol + "\" "
                + (p.desc() ? "DESC" : "ASC") + " NULLS LAST, t.id LIMIT :lim OFFSET :off", w.params());
        int pages = (int) Math.ceil(total / (double) p.size());
        return new PagedResponse<>(rows, p.page(), p.size(), total, pages, p.page() + 1 >= pages);
    }

    private SqlWhere where(Entity e, String q, Boolean active, Map<String, String> filters) {
        SqlWhere w = new SqlWhere().add("t.is_deleted = FALSE");
        if (active != null) w.eq("t.is_active", "active", active);
        if (q != null && !q.isBlank()) {
            String expr = "skus".equals(e.type()) ? labelExpr(e) + " || ' ' || t.ndc_code" : labelExpr(e);
            w.ilike(expr, "q", q.trim());
        }
        if (filters != null) {
            for (Field f : e.fields()) {
                String v = filters.get(f.name());
                if (v == null || v.isBlank()) continue;
                switch (f.type()) {
                    case FK, INT -> w.eq("t." + f.column(), "f_" + f.name(), Long.parseLong(v));
                    case BOOL -> w.eq("t." + f.column(), "f_" + f.name(), Boolean.parseBoolean(v));
                    case ENUM -> w.eq("t." + f.column(), "f_" + f.name(), v);
                    default -> w.ilike("t." + f.column(), "f_" + f.name(), v);
                }
            }
        }
        return w;
    }

    public Map<String, Object> get(String type, long id) {
        Entity e = entity(type);
        List<Map<String, Object>> rows = jdbc.queryForList(selectSql(e) + " WHERE t.id = :id AND t.is_deleted = FALSE",
                Map.of("id", id));
        if (rows.isEmpty()) throw new ResourceNotFoundException(e.singular() + " " + id + " not found");
        Map<String, Object> row = new LinkedHashMap<>(rows.get(0));
        row.put("usage", usage(e, id));
        row.put("history", history.forEntity(type, id));
        row.put("pendingRequests", jdbc.queryForList("""
                SELECT id, request_type AS "requestType", title, requested_by_name AS "requestedBy", requested_at AS "requestedAt"
                FROM wf_approval_request WHERE status = 'PENDING' AND entity_type = :t AND entity_id = :id""",
                Map.of("t", type, "id", id)));
        return row;
    }

    private long usage(Entity e, long id) {
        Long batch = batchContext.currentOrNull();
        Long n = jdbc.queryForObject(e.usageSql(), new MapSqlParameterSource("id", id).addValue("b", batch == null ? -1L : batch),
                Long.class);
        return n == null ? 0 : n;
    }

    public List<Map<String, Object>> options(String type, String q, int limit) {
        Entity e = entity(type);
        SqlWhere w = where(e, q, true, null);
        w.param("lim", Math.min(Math.max(limit, 1), 200));
        return jdbc.queryForList("SELECT t.id AS \"id\", " + labelExpr(e) + " AS \"label\" FROM " + e.table() + " t"
                + w.sql() + " ORDER BY 2 LIMIT :lim", w.params());
    }

    // ---------- change requests (maker) ----------

    @Transactional
    public ChangeResult requestCreate(String type, Map<String, Object> input, String justification) {
        Entity e = entity(type);
        Map<String, Object> values = validate(e, input, null, true);
        String title = "Create " + e.singular().toLowerCase() + " '" + display(e, values) + "'";
        long rid = approvals.create(ApprovalRequestService.MASTER_CREATE, type, null, title,
                Map.of("values", values), null, requireJustification(justification));
        return new ChangeResult(rid, "Submitted for approval");
    }

    @Transactional
    public ChangeResult requestUpdate(String type, long id, Map<String, Object> input, Long version, String justification) {
        Entity e = entity(type);
        Map<String, Object> current = currentValues(e, id);
        if (version != null && !Objects.equals(((Number) current.get("version")).longValue(), version)) {
            throw new ConflictException("This " + e.singular().toLowerCase() + " was changed by someone else. Reload and try again.");
        }
        Map<String, Object> merged = new LinkedHashMap<>(current);
        merged.putAll(input);
        Map<String, Object> values = validate(e, merged, id, true);
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> changes = new LinkedHashMap<>();
        for (Field f : e.fields()) {
            Object old = normalise(current.get(f.name()));
            Object nu = normalise(values.get(f.name()));
            if (!Objects.equals(old, nu)) {
                before.put(f.name(), old);
                changes.put(f.name(), nu);
            }
        }
        if (changes.isEmpty()) throw new BadRequestException("No changes to submit");
        if (changes.containsKey("active") && Boolean.FALSE.equals(changes.get("active"))) {
            long used = usage(e, id);
            if (used > 0) {
                // Allowed, but flagged to the approver: inactive masters still back published records.
                changes.put("_warning", "Record is referenced by " + used + " rows of the published dataset");
            }
        }
        String title = "Update " + e.singular().toLowerCase() + " '" + current.get("label") + "'";
        long rid = approvals.create(ApprovalRequestService.MASTER_UPDATE, type, id, title,
                Map.of("changes", changes, "version", current.get("version")), before, requireJustification(justification));
        return new ChangeResult(rid, "Submitted for approval");
    }

    @Transactional
    public ChangeResult requestDelete(String type, long id, String justification) {
        Entity e = entity(type);
        Map<String, Object> current = currentValues(e, id);
        long used = usage(e, id);
        if (used > 0) {
            throw new ConflictException(e.singular() + " is used by " + used
                    + " rows of the published dataset. Deactivate it instead of deleting it.");
        }
        String title = "Delete " + e.singular().toLowerCase() + " '" + current.get("label") + "'";
        long rid = approvals.create(ApprovalRequestService.MASTER_DELETE, type, id, title,
                Map.of("version", current.get("version")), current, requireJustification(justification));
        return new ChangeResult(rid, "Submitted for approval");
    }

    private static String requireJustification(String j) {
        if (j == null || j.isBlank()) throw new BadRequestException("A justification is required for master data changes");
        if (j.length() > 1000) throw new BadRequestException("Justification is too long (max 1000 characters)");
        return j.trim();
    }

    // ---------- apply (checker approved) ----------

    @SuppressWarnings("unchecked")
    @Transactional
    public void apply(String requestType, String type, Long id, Object payload, String approverName) {
        Entity e = entity(type);
        Map<String, Object> p = (Map<String, Object>) payload;
        switch (requestType) {
            case ApprovalRequestService.MASTER_CREATE -> insert(e, (Map<String, Object>) p.get("values"), approverName);
            case ApprovalRequestService.MASTER_UPDATE -> update(e, id, (Map<String, Object>) p.get("changes"),
                    ((Number) p.get("version")).longValue(), approverName);
            case ApprovalRequestService.MASTER_DELETE -> softDelete(e, id, ((Number) p.get("version")).longValue(), approverName);
            case ApprovalRequestService.MASTER_BULK -> {
                for (Object o : (List<Object>) p.get("rows")) {
                    Map<String, Object> r = (Map<String, Object>) o;
                    Map<String, Object> vals = (Map<String, Object>) r.get("values");
                    if ("CREATE".equals(r.get("action"))) insert(e, validate(e, vals, null, false), approverName);
                    else update(e, ((Number) r.get("id")).longValue(), vals, ((Number) r.get("version")).longValue(), approverName);
                }
            }
            default -> throw new BadRequestException("Unsupported request type " + requestType);
        }
        if ("corporations".equals(type) || "product-families".equals(type)) batchContext.evict();
    }

    private void insert(Entity e, Map<String, Object> values, String actor) {
        values = validate(e, values, null, false);
        List<String> cols = new ArrayList<>();
        List<String> params = new ArrayList<>();
        MapSqlParameterSource ps = new MapSqlParameterSource();
        for (Field f : e.fields()) {
            if (!values.containsKey(f.name())) continue;
            cols.add(f.column());
            params.add(":" + f.name());
            ps.addValue(f.name(), toDb(f, values.get(f.name())));
        }
        cols.add("created_by");
        params.add(":actor");
        cols.add("created_date");
        params.add(":now");
        cols.add("version");
        params.add("0");
        ps.addValue("actor", actor).addValue("now", LocalDateTime.now());
        Long id = jdbc.queryForObject("INSERT INTO " + e.table() + " (" + String.join(", ", cols) + ") VALUES ("
                + String.join(", ", params) + ") RETURNING id", ps, Long.class);
        if (Boolean.TRUE.equals(values.get("client")) && "corporations".equals(e.type())) clearOtherClients(id);
        history.recordAs(e.type(), id, "CREATE", null, values, "Approved by " + actor, actor);
    }

    private void update(Entity e, long id, Map<String, Object> changes, long version, String actor) {
        Map<String, Object> current = currentValues(e, id);
        if (((Number) current.get("version")).longValue() != version) {
            throw new ConflictException(e.singular() + " changed after this request was submitted; ask the requester to resubmit");
        }
        List<String> sets = new ArrayList<>();
        MapSqlParameterSource ps = new MapSqlParameterSource("id", id).addValue("v", version)
                .addValue("actor", actor).addValue("now", LocalDateTime.now());
        Map<String, Object> before = new LinkedHashMap<>();
        for (Field f : e.fields()) {
            if (!changes.containsKey(f.name())) continue;
            sets.add(f.column() + " = :" + f.name());
            ps.addValue(f.name(), toDb(f, changes.get(f.name())));
            before.put(f.name(), current.get(f.name()));
        }
        if (sets.isEmpty()) return;
        int n = jdbc.update("UPDATE " + e.table() + " SET " + String.join(", ", sets)
                + ", updated_by = :actor, last_modified_date = :now, version = version + 1 WHERE id = :id AND version = :v", ps);
        if (n == 0) throw new ConflictException(e.singular() + " was changed concurrently");
        if (Boolean.TRUE.equals(changes.get("client")) && "corporations".equals(e.type())) clearOtherClients(id);
        Map<String, Object> after = new LinkedHashMap<>(changes);
        after.remove("_warning");
        history.recordAs(e.type(), id, "UPDATE", before, after, "Approved by " + actor, actor);
    }

    private void softDelete(Entity e, long id, long version, String actor) {
        Map<String, Object> current = currentValues(e, id);
        if (usage(e, id) > 0) throw new ConflictException(e.singular() + " is now in use and cannot be deleted");
        int n = jdbc.update("UPDATE " + e.table() + " SET is_deleted = TRUE, is_active = FALSE, updated_by = :actor, "
                        + "last_modified_date = :now, version = version + 1 WHERE id = :id AND version = :v",
                new MapSqlParameterSource("id", id).addValue("v", version).addValue("actor", actor).addValue("now", LocalDateTime.now()));
        if (n == 0) throw new ConflictException(e.singular() + " changed after this request was submitted");
        history.recordAs(e.type(), id, "DELETE", current, null, "Approved by " + actor, actor);
    }

    private void clearOtherClients(long id) {
        jdbc.update("UPDATE md_corporation SET is_client = FALSE, version = version + 1 WHERE is_client AND id <> :id",
                Map.of("id", id));
    }

    // ---------- validation ----------

    private Map<String, Object> currentValues(Entity e, long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(selectSql(e) + " WHERE t.id = :id AND t.is_deleted = FALSE",
                Map.of("id", id));
        if (rows.isEmpty()) throw new ResourceNotFoundException(e.singular() + " " + id + " not found");
        return rows.get(0);
    }

    /** Coerces and validates input; returns values keyed by field name. Throws BadRequestException on errors. */
    Map<String, Object> validate(Entity e, Map<String, Object> input, Long selfId, boolean checkUnique) {
        List<String> errors = new ArrayList<>();
        Map<String, Object> out = coerce(e, input, errors);
        if (checkUnique && errors.isEmpty()) uniqueCheck(e, out, selfId, errors);
        if (!errors.isEmpty()) throw new BadRequestException("Validation failed: " + String.join("; ", errors));
        return out;
    }

    private Map<String, Object> coerce(Entity e, Map<String, Object> input, List<String> errors) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Field f : e.fields()) {
            Object raw = input.get(f.name());
            if (raw instanceof String s) raw = s.trim().isEmpty() ? null : s.trim();
            if (raw == null) {
                if (f.type() == FieldType.BOOL) {
                    out.put(f.name(), "active".equals(f.name()) || ("focus".equals(f.name())));
                    continue;
                }
                if (f.required()) errors.add(f.label() + " is required");
                else out.put(f.name(), null);
                continue;
            }
            try {
                Object v = switch (f.type()) {
                    case TEXT -> {
                        String s = String.valueOf(raw);
                        if (f.maxLength() != null && s.length() > f.maxLength())
                            throw new IllegalArgumentException("must be at most " + f.maxLength() + " characters");
                        if (f.pattern() != null && !Pattern.matches(f.pattern(), s))
                            throw new IllegalArgumentException("format is invalid (" + f.help() + ")");
                        yield s;
                    }
                    case BOOL -> raw instanceof Boolean b ? b
                            : List.of("true", "yes", "y", "1").contains(String.valueOf(raw).toLowerCase());
                    case INT -> {
                        long n = new BigDecimal(String.valueOf(raw)).longValueExact();
                        if (f.help() != null && f.help().startsWith(">") && n <= 0) throw new IllegalArgumentException("must be greater than zero");
                        yield n;
                    }
                    case DECIMAL -> {
                        BigDecimal d = new BigDecimal(String.valueOf(raw));
                        if (f.help() != null && f.help().startsWith(">") && d.signum() <= 0) throw new IllegalArgumentException("must be greater than zero");
                        yield d;
                    }
                    case DATE -> {
                        String s = String.valueOf(raw);
                        yield s.length() == 7 ? YearMonth.parse(s).atDay(1).toString() : LocalDate.parse(s.substring(0, 10)).toString();
                    }
                    case FK -> {
                        long ref = new BigDecimal(String.valueOf(raw)).longValueExact();
                        Entity re = entity(f.ref());
                        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + re.table() + " WHERE id = :id AND is_deleted = FALSE",
                                Map.of("id", ref), Long.class);
                        if (n == null || n == 0) throw new IllegalArgumentException("refers to a " + re.singular().toLowerCase() + " that does not exist");
                        yield ref;
                    }
                    case ENUM -> {
                        String s = String.valueOf(raw).toUpperCase();
                        if (!f.options().contains(s)) throw new IllegalArgumentException("must be one of " + f.options());
                        yield s;
                    }
                };
                out.put(f.name(), v);
            } catch (IllegalArgumentException | ArithmeticException ex) {
                String m = ex instanceof NumberFormatException || ex instanceof ArithmeticException
                        || ex.getMessage() == null ? "is not a valid " + f.type().name().toLowerCase() : ex.getMessage();
                errors.add(f.label() + " " + m);
            } catch (java.time.format.DateTimeParseException ex) {
                errors.add(f.label() + " is not a valid date (use YYYY-MM or YYYY-MM-DD)");
            }
        }
        return out;
    }

    private void uniqueCheck(Entity e, Map<String, Object> values, Long selfId, List<String> errors) {
        SqlWhere w = new SqlWhere().add("is_deleted = FALSE");
        List<String> labels = new ArrayList<>();
        for (String key : e.uniqueKey()) {
            Field f = e.fields().stream().filter(x -> x.name().equals(key)).findFirst().orElseThrow();
            w.add("LOWER(" + f.column() + ") = LOWER(:u_" + key + ")").param("u_" + key, String.valueOf(values.get(key)));
            labels.add(f.label());
        }
        if (selfId != null) w.add("id <> :self").param("self", selfId);
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + e.table() + w.sql(), w.params(), Long.class);
        if (n != null && n > 0) errors.add("Another " + e.singular().toLowerCase() + " already has this " + String.join(" + ", labels));
    }

    private static Object toDb(Field f, Object v) {
        if (v == null) return null;
        if (f.type() == FieldType.DATE) return java.sql.Date.valueOf(LocalDate.parse(String.valueOf(v)));
        if (f.type() == FieldType.DECIMAL) return new BigDecimal(String.valueOf(v));
        if (f.type() == FieldType.INT || f.type() == FieldType.FK) return ((Number) v).longValue();
        return v;
    }

    private static Object normalise(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
        if (v instanceof BigDecimal b) return b.stripTrailingZeros().toPlainString();
        if (v instanceof Integer || v instanceof Long || v instanceof Short) return ((Number) v).longValue();
        if (v instanceof Double d) return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
        return v;
    }

    private static String display(Entity e, Map<String, Object> v) {
        if ("skus".equals(e.type())) return v.get("ndcLabel") + " · " + v.get("packDesc");
        return String.valueOf(v.get("name"));
    }

    // ---------- Excel ----------

    public byte[] export(String type, String q, Boolean active) throws java.io.IOException {
        Entity e = entity(type);
        SqlWhere w = where(e, q, active, null);
        List<Map<String, Object>> rows = jdbc.queryForList(selectSql(e) + w.sql() + " ORDER BY \"label\"", w.params());
        List<XlsxWriter.Col> cols = new ArrayList<>();
        cols.add(new XlsxWriter.Col("id", "ID", XlsxWriter.Fmt.TEXT, 10));
        for (Field f : e.fields()) {
            if (f.type() == FieldType.FK) {
                cols.add(new XlsxWriter.Col(f.name(), f.label() + " ID", XlsxWriter.Fmt.TEXT, 12));
                cols.add(XlsxWriter.Col.text(f.name() + "Label", f.label()));
            } else {
                cols.add(XlsxWriter.Col.text(f.name(), f.label()));
            }
        }
        cols.add(new XlsxWriter.Col("version", "Version", XlsxWriter.Fmt.TEXT, 9));
        cols.add(XlsxWriter.Col.text("updatedBy", "Last changed by"));
        cols.add(XlsxWriter.Col.text("updatedAt", "Last changed at"));
        try (XlsxWriter x = new XlsxWriter()) {
            x.sheet(e.label(), cols, rows)
                    .about("Report", e.label() + " master data")
                    .about("Rows", rows.size())
                    .about("Exported by", CurrentUser.email())
                    .about("Exported at", LocalDateTime.now())
                    .about("Bulk upload", "Edit rows and upload this file on the same screen. Keep the ID and Version "
                            + "columns for updates; leave ID blank to create. Changes go to an approver before they apply.");
            return x.toBytes();
        }
    }

    /** Parses an uploaded sheet, validates each row and (unless dryRun) submits one bulk approval request. */
    @Transactional
    public BulkPreview bulkUpload(String type, MultipartFile file, boolean dryRun, String justification) throws Exception {
        Entity e = entity(type);
        if (file.isEmpty() || file.getOriginalFilename() == null || !file.getOriginalFilename().toLowerCase().endsWith(".xlsx")) {
            throw new BadRequestException("Upload an .xlsx file exported from this screen");
        }
        Path tmp = Files.createTempFile("md-bulk-", ".xlsx");
        try {
            file.transferTo(tmp);
            Map<String, Integer> header = new HashMap<>();
            List<Map<Integer, String>> data = new ArrayList<>();
            ExcelSheetReader.read(tmp, 0, (rowNo, cells) -> {
                if (header.isEmpty()) {
                    cells.forEach((i, v) -> { if (v != null) header.put(v.trim().toLowerCase(), i); });
                } else if (cells.values().stream().anyMatch(v -> v != null && !v.isBlank())) {
                    data.add(cells);
                }
                return data.size() <= 5000;
            });
            if (data.size() > 5000) throw new BadRequestException("Bulk upload is limited to 5,000 rows per file");
            Integer idCol = header.get("id");
            Integer verCol = header.get("version");
            List<BulkRow> details = new ArrayList<>();
            int creates = 0, updates = 0, unchanged = 0, invalid = 0;
            for (int i = 0; i < data.size(); i++) {
                Map<Integer, String> cells = data.get(i);
                Map<String, Object> input = new LinkedHashMap<>();
                for (Field f : e.fields()) {
                    Integer c = header.get((f.type() == FieldType.FK ? f.label() + " id" : f.label()).toLowerCase());
                    if (c != null) input.put(f.name(), cells.get(c));
                }
                List<String> errors = new ArrayList<>();
                String idText = idCol == null ? null : cells.get(idCol);
                Long id = idText == null || idText.isBlank() ? null : new BigDecimal(idText.trim()).longValue();
                String action;
                Map<String, Object> values;
                Long version = null;
                if (id == null) {
                    action = "CREATE";
                    values = coerce(e, input, errors);
                    if (errors.isEmpty()) uniqueCheck(e, values, null, errors);
                } else {
                    Map<String, Object> current;
                    try {
                        current = currentValues(e, id);
                    } catch (ResourceNotFoundException ex) {
                        errors.add("ID " + id + " does not exist");
                        details.add(new BulkRow(i + 2, "INVALID", id, input, errors));
                        invalid++;
                        continue;
                    }
                    Map<String, Object> merged = new LinkedHashMap<>(current);
                    input.forEach((k, v) -> { if (header.containsKey(k) || v != null) merged.put(k, v); });
                    values = coerce(e, merged, errors);
                    if (errors.isEmpty()) uniqueCheck(e, values, id, errors);
                    version = ((Number) current.get("version")).longValue();
                    if (verCol != null && cells.get(verCol) != null && !cells.get(verCol).isBlank()
                            && new BigDecimal(cells.get(verCol).trim()).longValue() != version) {
                        errors.add("Row was exported at version " + cells.get(verCol).trim() + " but the record is now at version " + version);
                    }
                    Map<String, Object> changes = new LinkedHashMap<>();
                    for (Field f : e.fields()) {
                        if (!Objects.equals(normalise(current.get(f.name())), normalise(values.get(f.name())))) {
                            changes.put(f.name(), values.get(f.name()));
                        }
                    }
                    if (errors.isEmpty() && changes.isEmpty()) {
                        unchanged++;
                        continue;
                    }
                    values = changes;
                    action = "UPDATE";
                }
                if (!errors.isEmpty()) {
                    invalid++;
                    details.add(new BulkRow(i + 2, "INVALID", id, input, errors));
                } else {
                    if ("CREATE".equals(action)) creates++;
                    else updates++;
                    details.add(new BulkRow(i + 2, action, id, values, List.of()));
                }
            }
            Long rid = null;
            if (!dryRun) {
                if (invalid > 0) throw new BadRequestException(invalid + " rows have errors; fix them and upload again");
                if (creates + updates == 0) throw new BadRequestException("The file contains no changes");
                List<Map<String, Object>> rows = new ArrayList<>();
                for (BulkRow b : details) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("action", b.action());
                    r.put("id", b.id());
                    r.put("values", b.values());
                    if (b.id() != null) r.put("version", currentValues(e, b.id()).get("version"));
                    rows.add(r);
                }
                rid = approvals.create(ApprovalRequestService.MASTER_BULK, type, null,
                        "Bulk upload: " + creates + " new and " + updates + " changed " + e.label().toLowerCase(),
                        Map.of("rows", rows, "file", file.getOriginalFilename()), null, requireJustification(justification));
            }
            return new BulkPreview(type, data.size(), creates, updates, unchanged, invalid,
                    details.size() > 500 ? details.subList(0, 500) : details, rid);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
