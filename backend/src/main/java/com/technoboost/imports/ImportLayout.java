package com.technoboost.imports;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maps the IQVIA MAT extract header row to known fields. Columns are matched by
 * name (not position), and measure columns are recognised by pattern so that a
 * later extract with new months or MAT years imports without code changes.
 */
public class ImportLayout {

    public enum Dim {
        PRODUCT_MAPPING("Product Mapping", true),
        MOLECULE("Combined Molecule", true),
        SALT("Combined Salt", true),
        FORM("Form (TLC3)", true),
        SUPER_CHANNEL("Super Channel", true),
        CHANNEL("Channel", true),
        CORPORATION("Corporation", true),
        MANUFACTURER("Manufacturer", true),
        STRENGTH("Strength", false),
        PACK_SIZE("Pack Size", true),
        PACK_QUANTITY("Pack Quantity", true),
        PACK("Pack", true),
        PRODUCT_SUM("Product Sum", true),
        PRODUCT("Product", true),
        BRAND_GENERIC("Brand/Generic", true),
        RX_STATUS("Rx Status", true),
        NDC("NDC", true),
        MAPPING("Mapping", false);

        public final String header;
        public final boolean required;

        Dim(String header, boolean required) {
            this.header = header;
            this.required = required;
        }
    }

    public enum Measure { SALES, UNITS, EACHES }

    /** A measure column: annual (MAT year) or monthly (period month). */
    public record MeasureColumn(int index, String header, boolean annual, int matYear, LocalDate month, Measure measure) {
        public String periodKey() {
            return annual ? "MAT " + matYear : month.toString().substring(0, 7);
        }
    }

    private static final Pattern MAT = Pattern.compile("^mat ([a-z]{3}) (\\d{4})_(sales \\$|nsp ext\\. units|eaches)$");
    private static final Pattern MONTH = Pattern.compile("^([a-z]{3}) (\\d{4})_(sales \\$|nsp ext\\. units|eaches)$");
    private static final DateTimeFormatter MON = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);

    private final Map<Dim, Integer> dims = new LinkedHashMap<>();
    private final List<MeasureColumn> measures = new ArrayList<>();
    private final List<String> unknownColumns = new ArrayList<>();
    private final List<Integer> blankHeaderColumns = new ArrayList<>();
    private String matEndMonth;

    public static String normalise(String h) {
        return h == null ? "" : h.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static ImportLayout fromHeader(Map<Integer, String> header) {
        ImportLayout l = new ImportLayout();
        Map<String, Dim> byName = new LinkedHashMap<>();
        for (Dim d : Dim.values()) byName.put(normalise(d.header), d);
        header.forEach((idx, raw) -> {
            String h = normalise(raw);
            if (h.isEmpty()) {
                l.blankHeaderColumns.add(idx);
                return;
            }
            Dim d = byName.get(h);
            if (d != null) {
                l.dims.putIfAbsent(d, idx);
                return;
            }
            Matcher m = MAT.matcher(h);
            if (m.matches()) {
                l.matEndMonth = m.group(1);
                l.measures.add(new MeasureColumn(idx, raw, true, Integer.parseInt(m.group(2)), null, measure(m.group(3))));
                return;
            }
            m = MONTH.matcher(h);
            if (m.matches()) {
                String mon = m.group(1).substring(0, 1).toUpperCase(Locale.ROOT) + m.group(1).substring(1);
                LocalDate month = java.time.YearMonth.parse(mon + " " + m.group(2), MON).atDay(1);
                l.measures.add(new MeasureColumn(idx, raw, false, 0, month, measure(m.group(3))));
                return;
            }
            l.unknownColumns.add(raw);
        });
        return l;
    }

    private static Measure measure(String s) {
        if (s.startsWith("sales")) return Measure.SALES;
        if (s.startsWith("nsp")) return Measure.UNITS;
        return Measure.EACHES;
    }

    public List<Dim> missingRequired() {
        List<Dim> missing = new ArrayList<>();
        for (Dim d : Dim.values()) if (d.required && !dims.containsKey(d)) missing.add(d);
        return missing;
    }

    public Integer index(Dim d) {
        return dims.get(d);
    }

    public List<MeasureColumn> measures() {
        return measures;
    }

    public List<String> unknownColumns() {
        return unknownColumns;
    }

    public List<Integer> blankHeaderColumns() {
        return blankHeaderColumns;
    }

    public String matEndMonth() {
        return matEndMonth;
    }

    public List<Integer> matYears() {
        return measures.stream().filter(MeasureColumn::annual).map(MeasureColumn::matYear).distinct().sorted().toList();
    }

    public List<LocalDate> months() {
        return measures.stream().filter(m -> !m.annual()).map(MeasureColumn::month).distinct().sorted().toList();
    }
}
