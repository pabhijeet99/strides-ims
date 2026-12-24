package com.technoboost.imports;

import com.technoboost.common.Json;
import com.technoboost.imports.ImportLayout.Dim;
import com.technoboost.imports.ImportLayout.Measure;
import com.technoboost.imports.ImportLayout.MeasureColumn;
import com.technoboost.system.SettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.util.CellReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses, validates, loads and reconciles one IQVIA MAT extract into a batch.
 * The source file is only read, never modified. Rows with ERROR issues are not
 * loaded; WARNING/INFO rows are loaded and flagged (mkt_record.dq_flags).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImportEngine {

    private static final Pattern NDC = Pattern.compile("^([A-Z]?\\d{10,11})\\s+(.*)$");
    private static final Pattern PRODUCT = Pattern.compile("^(.*) (\\d{2})/(\\d{4}) (\\S+)$");
    private static final Set<String> MARKET_TYPES = Set.of("BRAND", "GENERIC", "BRANDED GENERIC");
    private static final BigDecimal RECON_TOLERANCE = new BigDecimal("1.00");
    private static final int CHUNK = 5000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SettingService settings;
    private final Json json;

    public record Issue(Integer rowNo, String severity, String rule, String field, String value, String message) {
    }

    static final class Row {
        int rowNo;
        final String[] dim = new String[Dim.values().length];
        BigDecimal[] values;
        final List<Issue> issues = new ArrayList<>();
        boolean error;
        String mappingKey;
        boolean mappingDerived;

        String d(Dim d) {
            return dim[d.ordinal()];
        }

        void issue(String severity, String rule, String field, String value, String message) {
            issues.add(new Issue(rowNo, severity, rule, field, value == null ? null : truncate(value, 500), message));
            if ("ERROR".equals(severity)) error = true;
        }

        String skuKey() {
            return d(Dim.NDC) + "\u0001" + d(Dim.PACK);
        }
    }

    public record Result(String status, int totalRows, int loadedRows, int errorRows, int warningRows,
                         BigDecimal dqScore, String reconciliation, String message, String sheetName, String periodLabel) {
    }

    /** Runs the whole pipeline. Never throws: failures are reported in the result and on the batch. */
    public Result run(long batchId, Path file, String actor) {
        long started = System.currentTimeMillis();
        List<Issue> batchIssues = new ArrayList<>();
        try {
            // ---- 1. choose the worksheet (all sheets, hidden ones included, are inspected) ----
            List<ExcelSheetReader.SheetInfo> sheets = ExcelSheetReader.sheets(file);
            ExcelSheetReader.SheetInfo chosen = null;
            ImportLayout layout = null;
            for (ExcelSheetReader.SheetInfo s : sheets) {
                ImportLayout[] holder = new ImportLayout[1];
                ExcelSheetReader.read(file, s.index(), (rowNo, cells) -> {
                    holder[0] = ImportLayout.fromHeader(cells);
                    return false;
                });
                if (chosen == null && looksLikeMarketData(holder[0])) {
                    chosen = s;
                    layout = holder[0];
                } else {
                    batchIssues.add(new Issue(null, "INFO", "SHEET_IGNORED", "sheet", s.name(),
                            "Worksheet '" + s.name() + "' does not have the market data layout and was not imported"));
                }
            }
            if (chosen == null) {
                return fail(batchId, batchIssues, "No worksheet with Combined Molecule, Corporation and Sales/Units/Eaches columns was found", started, null);
            }
            List<Dim> missing = layout.missingRequired();
            for (Dim d : missing) {
                batchIssues.add(new Issue(1, "ERROR", "HEADER_MISSING", d.header, null, "Required column '" + d.header + "' is missing"));
            }
            if (layout.measures().isEmpty()) {
                batchIssues.add(new Issue(1, "ERROR", "HEADER_MISSING", "measures", null, "No MAT or monthly measure columns found"));
            }
            if (!missing.isEmpty() || layout.measures().isEmpty()) {
                return fail(batchId, batchIssues, "Header validation failed", started, chosen.name());
            }
            if (layout.index(Dim.PRODUCT_MAPPING) == null) {
                batchIssues.add(new Issue(1, "INFO", "PRODUCT_MAPPING_FROM_MOLECULE", Dim.PRODUCT_MAPPING.header, null,
                        "The file has no 'Product Mapping' column; product families are taken from 'Combined Molecule'"));
            }
            if (layout.index(Dim.MAPPING) == null) {
                batchIssues.add(new Issue(1, "INFO", "MAPPING_DERIVED", Dim.MAPPING.header, null,
                        "The file has no 'Mapping' column; it is computed as Combined Molecule & Form for every row"));
            }
            if (layout.derivedNote() != null) {
                batchIssues.add(new Issue(1, "INFO", "MAT_DERIVED_FROM_MONTHS", "measures", null, layout.derivedNote()));
            }
            for (String u : layout.unknownColumns()) {
                batchIssues.add(new Issue(1, "WARNING", "UNKNOWN_COLUMN", u, null, "Column '" + u + "' is not recognised and was ignored"));
            }

            // ---- 2. parse + row validation ----------------------------------------------------
            final ImportLayout lay = layout;
            List<Row> rows = new ArrayList<>(30_000);
            Set<Integer> blankCols = new HashSet<>(layout.blankHeaderColumns());
            Set<Integer> blankColsWithData = new HashSet<>();
            ExcelSheetReader.read(file, chosen.index(), (rowNo, cells) -> {
                if (rowNo == 1 || cells.isEmpty()) return true;
                for (Integer c : blankCols) {
                    if (cells.get(c) != null && !cells.get(c).isBlank()) blankColsWithData.add(c);
                }
                rows.add(parse(rowNo, cells, lay));
                return true;
            });
            for (Integer c : layout.blankHeaderColumns()) {
                String col = CellReference.convertNumToColString(c);
                batchIssues.add(blankColsWithData.contains(c)
                        ? new Issue(null, "WARNING", "UNMAPPED_COLUMN", col, null, "Column " + col + " has no header but contains values; ignored")
                        : new Issue(null, "INFO", "BLANK_COLUMN", col, null, "Column " + col + " is an empty spacer column; ignored"));
            }
            if (rows.isEmpty()) {
                return fail(batchId, batchIssues, "The worksheet has no data rows", started, chosen.name());
            }
            crossRowValidation(rows);

            // ---- 3. source totals ---------------------------------------------------------------
            Map<String, BigDecimal[]> sourceAll = totals(rows, layout, false);
            Map<String, BigDecimal[]> sourceValid = totals(rows, layout, true);
            List<Row> valid = rows.stream().filter(r -> !r.error).toList();

            // ---- 4. load masters + facts in one transaction ----------------------------------
            double band = settings.getDouble(SettingService.GROWTH_BAND, 10) / 100.0;
            String client = settings.get(SettingService.CLIENT_CORPORATION, "STRIDES PH CORP");
            tx.executeWithoutResult(status -> load(batchId, valid, lay, actor, band, client));

            // ---- 5. reconcile -----------------------------------------------------------------
            Map<String, BigDecimal[]> loaded = loadedTotals(batchId);
            Integer loadedCount = jdbc.queryForObject("SELECT COUNT(*) FROM mkt_record WHERE batch_id = ?", Integer.class, batchId);
            int loadedRows = loadedCount == null ? 0 : loadedCount;
            boolean matched = loadedRows == valid.size() && sameTotals(sourceValid, loaded);
            if (!matched) {
                batchIssues.add(new Issue(null, "ERROR", "RECONCILIATION", "totals", null,
                        "Loaded row count or totals do not match the valid source rows"));
            }

            List<Issue> all = new ArrayList<>(batchIssues);
            rows.forEach(r -> all.addAll(r.issues));
            saveIssues(batchId, all);

            int errorRows = (int) rows.stream().filter(r -> r.error).count();
            int warningRows = (int) rows.stream()
                    .filter(r -> !r.error && r.issues.stream().anyMatch(i -> "WARNING".equals(i.severity()))).count();
            BigDecimal score = BigDecimal.valueOf(Math.max(0, 100.0 * (1 - (errorRows + 0.25 * warningRows) / rows.size())))
                    .setScale(2, RoundingMode.HALF_UP);

            Map<String, Object> src = new LinkedHashMap<>();
            src.put("rows", Map.of("source", rows.size(), "valid", valid.size(), "rejected", errorRows));
            src.put("periods", toJson(sourceValid));
            src.put("allRowsPeriods", toJson(sourceAll));
            src.put("distinct", distinct(rows));
            src.put("matYears", layout.matYears());
            src.put("months", layout.months().stream().map(LocalDate::toString).toList());
            Map<String, Object> ld = new LinkedHashMap<>();
            ld.put("rows", Map.of("loaded", loadedRows));
            ld.put("periods", toJson(loaded));
            ld.put("distinct", loadedDistinct(batchId));

            String period = periodLabel(layout);
            String message = String.format("%,d rows read, %,d loaded, %,d rejected, %,d with warnings",
                    rows.size(), loadedRows, errorRows, warningRows);
            jdbc.update("""
                    UPDATE imp_batch SET status = ?, sheet_name = ?, period_label = ?, total_rows = ?, loaded_rows = ?,
                      error_rows = ?, warning_rows = ?, dq_score = ?, source_totals = ?, loaded_totals = ?,
                      reconciliation_status = ?, message = ?, processing_ms = ?, last_modified_date = ?, updated_by = ?
                    WHERE id = ?""",
                    matched ? "VALIDATED" : "FAILED", chosen.name(), period, rows.size(), loadedRows, errorRows, warningRows,
                    score, json.write(src), json.write(ld), matched ? "MATCHED" : "MISMATCH", message,
                    System.currentTimeMillis() - started, Timestamp.valueOf(LocalDateTime.now()), actor, batchId);
            log.info("Import batch {} processed in {} ms: {}", batchId, System.currentTimeMillis() - started, message);
            return new Result(matched ? "VALIDATED" : "FAILED", rows.size(), loadedRows, errorRows, warningRows, score,
                    matched ? "MATCHED" : "MISMATCH", message, chosen.name(), period);
        } catch (Exception e) {
            log.error("Import batch {} failed", batchId, e);
            batchIssues.add(new Issue(null, "ERROR", "PROCESSING_ERROR", null, null, truncate(String.valueOf(e.getMessage()), 900)));
            return fail(batchId, batchIssues, "Processing failed: " + truncate(String.valueOf(e.getMessage()), 500), started, null);
        }
    }

    // =====================================================================================
    // Parsing and row validation
    // =====================================================================================

    private Row parse(int rowNo, Map<Integer, String> cells, ImportLayout layout) {
        Row r = new Row();
        r.rowNo = rowNo;
        for (Dim d : Dim.values()) {
            Integer idx = layout.index(d);
            String v = idx == null ? null : cells.get(idx);
            r.dim[d.ordinal()] = v == null || v.isBlank() ? null : v.trim();
        }
        if (r.d(Dim.PRODUCT_MAPPING) == null && r.d(Dim.MOLECULE) != null) {
            r.dim[Dim.PRODUCT_MAPPING.ordinal()] = r.d(Dim.MOLECULE);
            if (layout.index(Dim.PRODUCT_MAPPING) != null) {
                r.issue("INFO", "PRODUCT_MAPPING_FROM_MOLECULE", "Product Mapping", null,
                        "Product Mapping was blank; Combined Molecule is used as the product family");
            }
        }
        if (r.d(Dim.CHANNEL) == null && r.d(Dim.SUPER_CHANNEL) != null) {
            r.dim[Dim.CHANNEL.ordinal()] = r.d(Dim.SUPER_CHANNEL) + " (channel not given)";
            r.issue("WARNING", "CHANNEL_BLANK", "Channel", null,
                    "Channel was blank; the row is kept under its super channel " + r.d(Dim.SUPER_CHANNEL));
        }
        for (Dim d : Dim.values()) {
            if (d.required && r.d(d) == null) {
                r.issue("ERROR", "REQUIRED_FIELD", d.header, null, d.header + " is required");
            }
        }
        if (r.d(Dim.STRENGTH) == null) {
            r.issue("WARNING", "MISSING_STRENGTH", Dim.STRENGTH.header, null, "Strength is blank");
        }
        String ndc = r.d(Dim.NDC);
        if (ndc != null) {
            Matcher m = NDC.matcher(ndc);
            if (!m.matches()) {
                r.issue("ERROR", "NDC_FORMAT", "NDC", ndc, "NDC must start with an 11-digit code (optionally prefixed by one IQVIA letter code)");
            } else {
                if (Character.isLetter(m.group(1).charAt(0))) {
                    r.issue("INFO", "NDC_RELABELER", "NDC", ndc, "IQVIA proprietary code (letter prefix, e.g. R = relabeler, P = pseudo-NDC) rather than an FDA NDC");
                }
                if (r.d(Dim.PACK) != null && !m.group(2).trim().equals(r.d(Dim.PACK))) {
                r.issue("WARNING", "NDC_PACK_MISMATCH", "NDC", ndc,
                        "Pack text in NDC ('" + m.group(2).trim() + "') differs from Pack ('" + r.d(Dim.PACK) + "')");
                }
            }
        }
        String mt = r.d(Dim.BRAND_GENERIC);
        if (mt != null && !MARKET_TYPES.contains(mt)) {
            r.issue("ERROR", "MARKET_TYPE", "Brand/Generic", mt, "Brand/Generic must be BRAND, GENERIC or BRANDED GENERIC");
        }
        positive(r, Dim.PACK_SIZE);
        positive(r, Dim.PACK_QUANTITY);
        String form = r.d(Dim.FORM);
        if (form != null && !form.matches("^\\S{3}\\s+.+$")) {
            r.issue("WARNING", "FORM_CODE", "Form (TLC3)", form, "Form does not start with a 3-character TLC3 code");
        }
        String product = r.d(Dim.PRODUCT);
        if (product != null && !PRODUCT.matcher(product).matches()) {
            r.issue("WARNING", "PRODUCT_PATTERN", "Product", product, "Product does not follow 'NAME MM/YYYY LABELER'");
        }
        if (r.d(Dim.MOLECULE) != null && form != null) {
            String expected = r.d(Dim.MOLECULE) + form;
            String actual = r.d(Dim.MAPPING);
            if (actual == null && layout.index(Dim.MAPPING) == null) {
                r.mappingKey = expected;
                r.mappingDerived = true;
            } else if (actual == null) {
                r.mappingKey = expected;
                r.mappingDerived = true;
                r.issue("INFO", "MAPPING_DERIVED", "Mapping", null,
                        "Mapping was blank (formula not filled down); recomputed as Combined Molecule & Form");
            } else if (!actual.equals(expected)) {
                r.mappingKey = actual;
                r.issue("ERROR", "MAPPING_MISMATCH", "Mapping", actual,
                        "Mapping does not equal Combined Molecule & Form ('" + expected + "')");
            } else {
                r.mappingKey = actual;
            }
        }
        List<MeasureColumn> ms = layout.measures();
        r.values = new BigDecimal[ms.size()];
        boolean any = false;
        for (int i = 0; i < ms.size(); i++) {
            if (ms.get(i).derived()) continue;
            String raw = cells.get(ms.get(i).index());
            if (raw == null || raw.isBlank()) continue;
            try {
                BigDecimal v = new BigDecimal(raw.trim().replace(",", ""));
                if (v.signum() < 0) {
                    r.issue("ERROR", "NEGATIVE_VALUE", ms.get(i).header(), raw, "Negative values are not allowed");
                }
                r.values[i] = v;
                any = true;
            } catch (NumberFormatException e) {
                r.issue("ERROR", "NUMERIC_FORMAT", ms.get(i).header(), raw, "Value is not a number");
            }
        }
        for (int i = 0; i < ms.size(); i++) {
            MeasureColumn c = ms.get(i);
            if (!c.derived()) continue;
            BigDecimal sum = null;
            for (int j = 0; j < ms.size(); j++) {
                MeasureColumn mc = ms.get(j);
                if (mc.annual() || mc.measure() != c.measure() || r.values[j] == null || !c.derivedFrom().contains(mc.month())) continue;
                sum = (sum == null ? BigDecimal.ZERO : sum).add(r.values[j]);
            }
            r.values[i] = sum;
        }
        if (!any) {
            r.issue("WARNING", "NO_MEASURES", "measures", null, "Row has no sales, units or eaches in any period");
        }
        monthlyReconciliation(r, layout);
        return r;
    }

    private void positive(Row r, Dim d) {
        String v = r.d(d);
        if (v == null) return;
        try {
            if (new BigDecimal(v).signum() <= 0) {
                r.issue("ERROR", "PACK_NUMERIC", d.header, v, d.header + " must be greater than zero");
            }
        } catch (NumberFormatException e) {
            r.issue("ERROR", "PACK_NUMERIC", d.header, v, d.header + " must be numeric");
        }
    }

    /** BR-6: the 12 monthly values ending at the latest MAT month must add up to that MAT value. */
    private void monthlyReconciliation(Row r, ImportLayout layout) {
        List<Integer> years = layout.matYears();
        List<LocalDate> months = layout.months();
        if (years.isEmpty() || months.size() < 12) return;
        LocalDate lastMonth = months.get(months.size() - 1);
        int latestYear = years.get(years.size() - 1);
        if (lastMonth.getYear() != latestYear) return;
        for (Measure measure : new Measure[]{Measure.SALES, Measure.UNITS}) {
            BigDecimal monthly = BigDecimal.ZERO;
            BigDecimal mat = null;
            for (int i = 0; i < layout.measures().size(); i++) {
                MeasureColumn c = layout.measures().get(i);
                if (c.measure() != measure || r.values[i] == null) continue;
                if (c.annual() && c.matYear() == latestYear) mat = r.values[i];
                if (!c.annual() && !c.month().isAfter(lastMonth) && c.month().isAfter(lastMonth.minusMonths(12))) {
                    monthly = monthly.add(r.values[i]);
                }
            }
            BigDecimal matV = mat == null ? BigDecimal.ZERO : mat;
            if (monthly.subtract(matV).abs().compareTo(RECON_TOLERANCE) > 0) {
                r.issue("WARNING", "MAT_MONTHLY_RECON", measure.name(), matV.toPlainString(),
                        "12-month sum (" + monthly.toPlainString() + ") differs from MAT " + latestYear + " "
                                + measure.name().toLowerCase() + " (" + matV.toPlainString() + ")");
            }
        }
    }

    private void crossRowValidation(List<Row> rows) {
        Map<String, String> channelSuper = new HashMap<>();
        Map<String, String> manufacturerCorp = new HashMap<>();
        Map<String, String> skuSignature = new HashMap<>();
        Map<String, Integer> businessKey = new HashMap<>();
        for (Row r : rows) {
            if (r.error) continue;
            String prev = channelSuper.putIfAbsent(r.d(Dim.CHANNEL), r.d(Dim.SUPER_CHANNEL));
            if (prev != null && !prev.equals(r.d(Dim.SUPER_CHANNEL))) {
                r.issue("ERROR", "CHANNEL_HIERARCHY", "Super Channel", r.d(Dim.SUPER_CHANNEL),
                        "Channel " + r.d(Dim.CHANNEL) + " already belongs to super channel " + prev);
            }
            prev = manufacturerCorp.putIfAbsent(r.d(Dim.MANUFACTURER), r.d(Dim.CORPORATION));
            if (prev != null && !prev.equals(r.d(Dim.CORPORATION))) {
                r.issue("WARNING", "MANUFACTURER_CORP", "Corporation", r.d(Dim.CORPORATION),
                        "Manufacturer " + r.d(Dim.MANUFACTURER) + " is also reported under corporation " + prev
                                + "; the row keeps the corporation given in the source");
            }
            String sig = String.join("|", Objects.toString(r.d(Dim.PRODUCT_MAPPING)), r.d(Dim.PRODUCT),
                    r.d(Dim.MANUFACTURER), r.d(Dim.SALT), r.d(Dim.FORM));
            prev = skuSignature.putIfAbsent(r.skuKey(), sig);
            if (prev != null && !prev.equals(sig)) {
                r.issue("ERROR", "SKU_CONFLICT", "NDC", r.d(Dim.NDC),
                        "The same NDC + Pack is reported with different product attributes on another row");
            }
            Integer first = businessKey.putIfAbsent(r.skuKey() + "\u0001" + r.d(Dim.CHANNEL), r.rowNo);
            if (first != null) {
                r.issue("ERROR", "DUPLICATE_KEY", "NDC", r.d(Dim.NDC),
                        "Duplicate of row " + first + " (same NDC, Pack and Channel)");
            }
        }
    }

    // =====================================================================================
    // Loading
    // =====================================================================================

    private void load(long batchId, List<Row> rows, ImportLayout layout, String actor, double band, String client) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        Masters m = new Masters();

        List<Long> ids = rows.isEmpty() ? List.of()
                : jdbc.queryForList("SELECT nextval('mkt_record_id_seq') FROM generate_series(1, ?)", Long.class, rows.size());
        List<Object[]> recordArgs = new ArrayList<>(rows.size());
        Map<Long, Object[]> skuAttrArgs = new LinkedHashMap<>();
        List<Object[]> annualArgs = new ArrayList<>();
        List<Object[]> monthlyArgs = new ArrayList<>();
        List<Integer> years = layout.matYears();
        List<LocalDate> months = layout.months();
        List<MeasureColumn> ms = layout.measures();

        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            long id = ids.get(i);
            long superId = m.id("lkp_super_channel", r.d(Dim.SUPER_CHANNEL), () -> insert(
                    "INSERT INTO lkp_super_channel (name, sort_order, created_by, created_date, version) VALUES (?, 0, ?, ?, 0) RETURNING id",
                    r.d(Dim.SUPER_CHANNEL), actor, now));
            long channelId = m.id("lkp_channel", r.d(Dim.CHANNEL), () -> insert(
                    "INSERT INTO lkp_channel (name, super_channel_id, created_by, created_date, version) VALUES (?, ?, ?, ?, 0) RETURNING id",
                    r.d(Dim.CHANNEL), superId, actor, now));
            String form = r.d(Dim.FORM);
            long formId = m.id("lkp_dosage_form", form, () -> {
                String[] parts = form.split("\\s+", 2);
                return insert("INSERT INTO lkp_dosage_form (code, name, description, created_by, created_date, version) VALUES (?, ?, ?, ?, ?, 0) RETURNING id",
                        truncate(parts[0], 10), form, parts.length > 1 ? parts[1] : form, actor, now);
            });
            long moleculeId = m.id("md_molecule", r.d(Dim.MOLECULE), () -> insert(
                    "INSERT INTO md_molecule (name, is_combination, created_by, created_date, version) VALUES (?, ?, ?, ?, 0) RETURNING id",
                    r.d(Dim.MOLECULE), r.d(Dim.MOLECULE).contains("!"), actor, now));
            long saltId = m.id("md_salt", r.d(Dim.SALT), () -> insert(
                    "INSERT INTO md_salt (name, molecule_id, created_by, created_date, version) VALUES (?, ?, ?, ?, 0) RETURNING id",
                    r.d(Dim.SALT), moleculeId, actor, now));
            long familyId = m.id("md_product_family", r.d(Dim.PRODUCT_MAPPING), () -> insert(
                    "INSERT INTO md_product_family (name, molecule_id, is_focus, created_by, created_date, version) VALUES (?, ?, TRUE, ?, ?, 0) RETURNING id",
                    r.d(Dim.PRODUCT_MAPPING), moleculeId, actor, now));
            long corpId = m.id("md_corporation", r.d(Dim.CORPORATION), () -> insert(
                    "INSERT INTO md_corporation (name, is_client, created_by, created_date, version) VALUES (?, ?, ?, ?, 0) RETURNING id",
                    r.d(Dim.CORPORATION), r.d(Dim.CORPORATION).equalsIgnoreCase(client), actor, now));
            long manufacturerId = m.id("md_manufacturer", r.d(Dim.MANUFACTURER), () -> insert(
                    "INSERT INTO md_manufacturer (name, corporation_id, created_by, created_date, version) VALUES (?, ?, ?, ?, 0) RETURNING id",
                    r.d(Dim.MANUFACTURER), corpId, actor, now));
            long groupId = m.id("md_product_group", r.d(Dim.PRODUCT_SUM), () -> insert(
                    "INSERT INTO md_product_group (name, created_by, created_date, version) VALUES (?, ?, ?, 0) RETURNING id",
                    r.d(Dim.PRODUCT_SUM), actor, now));
            long productId = m.id("md_product", r.d(Dim.PRODUCT), () -> {
                Matcher pm = PRODUCT.matcher(r.d(Dim.PRODUCT));
                Date launch = null;
                String labeler = null;
                if (pm.matches()) {
                    int month = Integer.parseInt(pm.group(2));
                    if (month >= 1 && month <= 12) launch = Date.valueOf(LocalDate.of(Integer.parseInt(pm.group(3)), month, 1));
                    labeler = truncate(pm.group(4), 20);
                }
                return insert("INSERT INTO md_product (name, product_group_id, manufacturer_id, market_type, launch_month, labeler_code, created_by, created_date, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0) RETURNING id",
                        r.d(Dim.PRODUCT), groupId, manufacturerId, r.d(Dim.BRAND_GENERIC), launch, labeler, actor, now);
            });
            long skuId = m.id("md_sku", r.skuKey(), () -> {
                Matcher nm = NDC.matcher(r.d(Dim.NDC));
                String code = nm.matches() ? nm.group(1) : truncate(r.d(Dim.NDC), 11);
                return insert("INSERT INTO md_sku (ndc_code, ndc_label, pack_desc, strength, pack_size, pack_quantity, rx_status, product_id, salt_id, dosage_form_id, product_family_id, created_by, created_date, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0) RETURNING id",
                        code, r.d(Dim.NDC), r.d(Dim.PACK), r.d(Dim.STRENGTH), new BigDecimal(r.d(Dim.PACK_SIZE)).intValue(),
                        new BigDecimal(r.d(Dim.PACK_QUANTITY)), r.d(Dim.RX_STATUS), productId, saltId, formId, familyId, actor, now);
            });

            // This upload's own strength and pack for the SKU (the master keeps the first upload's values).
            skuAttrArgs.putIfAbsent(skuId, new Object[]{batchId, skuId, r.d(Dim.STRENGTH), new BigDecimal(r.d(Dim.PACK_SIZE)).intValue(),
                    new BigDecimal(r.d(Dim.PACK_QUANTITY))});

            String flags = r.issues.stream().map(Issue::rule).distinct().reduce((a, b) -> a + "," + b).orElse(null);
            recordArgs.add(new Object[]{id, batchId, r.rowNo, skuId, channelId, familyId, moleculeId, corpId, manufacturerId,
                    formId, superId, r.d(Dim.BRAND_GENERIC), truncate(r.mappingKey, 400), r.mappingDerived,
                    lifecycle(r, layout, years, band), truncate(flags, 500)});

            for (int y : years) {
                BigDecimal[] v = pick(r, ms, true, y, null);
                if (v != null) annualArgs.add(new Object[]{id, y, v[0], v[1], v[2]});
            }
            for (LocalDate mo : months) {
                BigDecimal[] v = pick(r, ms, false, 0, mo);
                if (v != null) monthlyArgs.add(new Object[]{id, Date.valueOf(mo), v[0], v[1], v[2]});
            }
        }
        batch("""
                INSERT INTO mkt_record (id, batch_id, source_row_no, sku_id, channel_id, product_family_id, molecule_id,
                  corporation_id, manufacturer_id, dosage_form_id, super_channel_id, market_type, mapping_key,
                  mapping_derived, lifecycle_status, dq_flags) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""", recordArgs);
        batch("INSERT INTO mkt_sku_batch_attr (batch_id, sku_id, strength, pack_size, pack_quantity) VALUES (?,?,?,?,?)",
                new ArrayList<>(skuAttrArgs.values()));
        batch("INSERT INTO mkt_annual_value (record_id, mat_year, sales_usd, units, eaches) VALUES (?,?,?,?,?)", annualArgs);
        batch("INSERT INTO mkt_monthly_value (record_id, period_month, sales_usd, units, eaches) VALUES (?,?,?,?,?)", monthlyArgs);
    }

    private BigDecimal[] pick(Row r, List<MeasureColumn> ms, boolean annual, int year, LocalDate month) {
        BigDecimal[] out = new BigDecimal[3];
        boolean any = false;
        for (int i = 0; i < ms.size(); i++) {
            MeasureColumn c = ms.get(i);
            if (c.annual() != annual || r.values[i] == null) continue;
            if (annual ? c.matYear() != year : !c.month().equals(month)) continue;
            out[c.measure().ordinal()] = r.values[i].setScale(2, RoundingMode.HALF_UP);
            any = true;
        }
        return any ? out : null;
    }

    private String lifecycle(Row r, ImportLayout layout, List<Integer> years, double band) {
        if (years.size() < 2) return null;
        List<MeasureColumn> ms = layout.measures();
        Map<Integer, BigDecimal> sales = new TreeMap<>();
        for (int i = 0; i < ms.size(); i++) {
            MeasureColumn c = ms.get(i);
            if (c.annual() && c.measure() == Measure.SALES && r.values[i] != null) sales.put(c.matYear(), r.values[i]);
        }
        int latest = years.get(years.size() - 1);
        BigDecimal cur = sales.getOrDefault(latest, BigDecimal.ZERO);
        BigDecimal prev = sales.getOrDefault(latest - 1, BigDecimal.ZERO);
        boolean earlier = sales.entrySet().stream().anyMatch(e -> e.getKey() < latest && e.getValue().signum() > 0);
        if (cur.signum() > 0 && !earlier) return "NEW";
        if (cur.signum() == 0 && prev.signum() > 0) return "DISCONTINUED";
        if (cur.signum() == 0) return "INACTIVE";
        if (prev.signum() == 0) return "GROWING";
        double g = cur.subtract(prev).doubleValue() / prev.doubleValue();
        if (g >= band) return "GROWING";
        if (g <= -band) return "DECLINING";
        return "STABLE";
    }

    /** Name → id caches for master tables, filled lazily from the database. */
    private final class Masters {
        private final Map<String, Map<String, Long>> cache = new HashMap<>();

        long id(String table, String key, Supplier<Long> creator) {
            Map<String, Long> map = cache.computeIfAbsent(table, t -> {
                Map<String, Long> loaded = new HashMap<>();
                String sql = t.equals("md_sku")
                        ? "SELECT ndc_label || chr(1) || pack_desc AS k, id FROM md_sku"
                        : "SELECT name AS k, id FROM " + t;
                jdbc.query(sql, rs -> {
                    loaded.put(rs.getString("k"), rs.getLong("id"));
                });
                return loaded;
            });
            Long id = map.get(key);
            if (id == null) {
                id = creator.get();
                map.put(key, id);
            }
            return id;
        }
    }

    private long insert(String sql, Object... args) {
        Long id = jdbc.queryForObject(sql, Long.class, args);
        if (id == null) throw new IllegalStateException("Insert returned no id");
        return id;
    }

    private void batch(String sql, List<Object[]> args) {
        for (int i = 0; i < args.size(); i += CHUNK) {
            jdbc.batchUpdate(sql, args.subList(i, Math.min(args.size(), i + CHUNK)));
        }
    }

    // =====================================================================================
    // Totals and reconciliation
    // =====================================================================================

    private Map<String, BigDecimal[]> totals(List<Row> rows, ImportLayout layout, boolean validOnly) {
        Map<String, BigDecimal[]> t = new TreeMap<>();
        List<MeasureColumn> ms = layout.measures();
        for (Row r : rows) {
            if (validOnly && r.error) continue;
            for (int i = 0; i < ms.size(); i++) {
                if (r.values[i] == null) continue;
                BigDecimal[] acc = t.computeIfAbsent(ms.get(i).periodKey(),
                        k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                int idx = ms.get(i).measure().ordinal();
                acc[idx] = acc[idx].add(r.values[i].setScale(2, RoundingMode.HALF_UP));
            }
        }
        return t;
    }

    private Map<String, BigDecimal[]> loadedTotals(long batchId) {
        Map<String, BigDecimal[]> t = new TreeMap<>();
        jdbc.query("""
                SELECT 'MAT ' || a.mat_year AS k, COALESCE(SUM(a.sales_usd),0) s, COALESCE(SUM(a.units),0) u, COALESCE(SUM(a.eaches),0) e
                FROM mkt_annual_value a JOIN mkt_record r ON r.id = a.record_id WHERE r.batch_id = ? GROUP BY a.mat_year
                UNION ALL
                SELECT to_char(m.period_month, 'YYYY-MM'), COALESCE(SUM(m.sales_usd),0), COALESCE(SUM(m.units),0), COALESCE(SUM(m.eaches),0)
                FROM mkt_monthly_value m JOIN mkt_record r ON r.id = m.record_id WHERE r.batch_id = ? GROUP BY m.period_month
                """, rs -> {
            t.put(rs.getString("k"), new BigDecimal[]{rs.getBigDecimal("s"), rs.getBigDecimal("u"), rs.getBigDecimal("e")});
        }, batchId, batchId);
        return t;
    }

    private boolean sameTotals(Map<String, BigDecimal[]> a, Map<String, BigDecimal[]> b) {
        if (!a.keySet().equals(b.keySet())) return false;
        BigDecimal tolerance = new BigDecimal("0.5");
        for (String k : a.keySet()) {
            for (int i = 0; i < 3; i++) {
                if (a.get(k)[i].subtract(b.get(k)[i]).abs().compareTo(tolerance) > 0) return false;
            }
        }
        return true;
    }

    private Map<String, Map<String, BigDecimal>> toJson(Map<String, BigDecimal[]> t) {
        Map<String, Map<String, BigDecimal>> out = new LinkedHashMap<>();
        t.forEach((k, v) -> out.put(k, Map.of("sales", v[0], "units", v[1], "eaches", v[2])));
        return out;
    }

    private Map<String, Integer> distinct(List<Row> rows) {
        Map<String, Integer> d = new LinkedHashMap<>();
        d.put("productFamilies", (int) rows.stream().map(r -> r.d(Dim.PRODUCT_MAPPING)).filter(Objects::nonNull).distinct().count());
        d.put("corporations", (int) rows.stream().map(r -> r.d(Dim.CORPORATION)).filter(Objects::nonNull).distinct().count());
        d.put("ndcs", (int) rows.stream().map(r -> r.d(Dim.NDC)).filter(Objects::nonNull).distinct().count());
        d.put("channels", (int) rows.stream().map(r -> r.d(Dim.CHANNEL)).filter(Objects::nonNull).distinct().count());
        return d;
    }

    private Map<String, Object> loadedDistinct(long batchId) {
        return jdbc.queryForMap("""
                SELECT COUNT(DISTINCT r.product_family_id) AS "productFamilies", COUNT(DISTINCT r.corporation_id) AS "corporations",
                       COUNT(DISTINCT s.ndc_label) AS "ndcs", COUNT(DISTINCT r.channel_id) AS "channels"
                FROM mkt_record r JOIN md_sku s ON s.id = r.sku_id WHERE r.batch_id = ?""", batchId);
    }

    private static boolean looksLikeMarketData(ImportLayout l) {
        return l != null && (l.index(Dim.PRODUCT_MAPPING) != null || l.index(Dim.MOLECULE) != null)
                && l.index(Dim.CORPORATION) != null && !l.measures().isEmpty();
    }

    private String periodLabel(ImportLayout layout) {
        if (layout.partialLabel() != null) return layout.partialLabel();
        List<Integer> y = layout.matYears();
        if (y.isEmpty()) return null;
        String mon = layout.matEndMonth() == null ? ""
                : layout.matEndMonth().substring(0, 1).toUpperCase() + layout.matEndMonth().substring(1) + " ";
        return "MAT " + mon + y.get(y.size() - 1);
    }

    private void saveIssues(long batchId, List<Issue> issues) {
        List<Object[]> args = issues.stream().map(i -> new Object[]{batchId, i.rowNo(), i.severity(), i.rule(),
                truncate(i.field(), 100), i.value(), truncate(i.message(), 1000)}).toList();
        batch("INSERT INTO imp_issue (batch_id, row_no, severity, rule_code, field_name, field_value, message) VALUES (?,?,?,?,?,?,?)", args);
    }

    private Result fail(long batchId, List<Issue> issues, String message, long started, String sheet) {
        try {
            saveIssues(batchId, issues);
            jdbc.update("UPDATE imp_batch SET status = 'FAILED', sheet_name = ?, message = ?, processing_ms = ?, last_modified_date = ? WHERE id = ?",
                    sheet, truncate(message, 2000), System.currentTimeMillis() - started, Timestamp.valueOf(LocalDateTime.now()), batchId);
        } catch (Exception e) {
            log.error("Could not record failure for batch {}", batchId, e);
        }
        return new Result("FAILED", 0, 0, 0, 0, null, null, message, sheet, null);
    }

    static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
