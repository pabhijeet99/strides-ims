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
        PRODUCT_MAPPING("Product Mapping", false),   // optional: falls back to Combined Molecule
        MOLECULE("Combined Molecule", true),
        SALT("Combined Salt", true),
        FORM("Form (TLC3)", true),
        SUPER_CHANNEL("Super Channel", true),
        CHANNEL("Channel", false),                   // optional per row: blank falls back to Super Channel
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
    public record MeasureColumn(int index, String header, boolean annual, int matYear, LocalDate month, Measure measure,
                                List<LocalDate> derivedFrom) {
        MeasureColumn(int index, String header, boolean annual, int matYear, LocalDate month, Measure measure) {
            this(index, header, annual, matYear, month, measure, null);
        }

        /** True for an annual value the file does not have, summed from its monthly columns. */
        public boolean derived() {
            return derivedFrom != null;
        }

        public String periodKey() {
            return annual ? "MAT " + matYear : month.toString().substring(0, 7);
        }
    }

    private static final String MEASURE = "(sales \\$|nsp ext\\. units|eaches)";
    // Period first ("MAT Mar 2026_Sales $", "Apr 2025_Sales $") or measure first ("Sales $ MAT Dec 2025", "Sales $ Jan 2025").
    private static final Pattern MAT = Pattern.compile("^mat ([a-z]{3}) (\\d{4}) ?[_-]? ?" + MEASURE + "$");
    private static final Pattern MONTH = Pattern.compile("^([a-z]{3}) (\\d{4}) ?[_-]? ?" + MEASURE + "$");
    private static final Pattern MAT_MF = Pattern.compile("^" + MEASURE + " ?[_-]? ?mat ([a-z]{3}) (\\d{4})$");
    private static final Pattern MONTH_MF = Pattern.compile("^" + MEASURE + " ?[_-]? ?([a-z]{3}) (\\d{4})$");
    private static final DateTimeFormatter MON = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);

    private final Map<Dim, Integer> dims = new LinkedHashMap<>();
    private final List<MeasureColumn> measures = new ArrayList<>();
    private final List<String> unknownColumns = new ArrayList<>();
    private final List<Integer> blankHeaderColumns = new ArrayList<>();
    private String matEndMonth;
    private String derivedNote;
    private String partialLabel;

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
            String[] p = period(h);
            if (p != null) {
                Measure measure = measure(p[3]);
                if (p[0] != null) {
                    l.matEndMonth = p[1];
                    l.measures.add(new MeasureColumn(idx, raw, true, Integer.parseInt(p[2]), null, measure));
                } else {
                    String mon = p[1].substring(0, 1).toUpperCase(Locale.ROOT) + p[1].substring(1);
                    LocalDate month = java.time.YearMonth.parse(mon + " " + p[2], MON).atDay(1);
                    l.measures.add(new MeasureColumn(idx, raw, false, 0, month, measure));
                }
                return;
            }
            l.unknownColumns.add(raw);
        });
        l.deriveAnnualFromMonths();
        return l;
    }

    /** {isMat ? "mat" : null, month (3 letters), year, measure} or null when the header is not a measure column. */
    private static String[] period(String h) {
        Matcher m = MAT.matcher(h);
        if (m.matches()) return new String[]{"mat", m.group(1), m.group(2), m.group(3)};
        m = MAT_MF.matcher(h);
        if (m.matches()) return new String[]{"mat", m.group(2), m.group(3), m.group(1)};
        m = MONTH.matcher(h);
        if (m.matches() && isMonth(m.group(1))) return new String[]{null, m.group(1), m.group(2), m.group(3)};
        m = MONTH_MF.matcher(h);
        if (m.matches() && isMonth(m.group(2))) return new String[]{null, m.group(2), m.group(3), m.group(1)};
        return null;
    }

    private static boolean isMonth(String mon) {
        return List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").contains(mon);
    }

    /**
     * A file with monthly columns but no MAT columns still gets annual figures, so every
     * screen works: with 12 months or more, one MAT per complete 12-month window ending at
     * the latest month (and the same month in earlier years); with fewer than 12 months,
     * one period that is the sum of all the months in the file.
     */
    private void deriveAnnualFromMonths() {
        if (measures.stream().anyMatch(MeasureColumn::annual)) return;
        List<LocalDate> all = months();
        if (all.isEmpty()) return;
        LocalDate last = all.get(all.size() - 1);
        java.util.Set<LocalDate> have = new java.util.HashSet<>(all);
        java.util.Map<Integer, List<LocalDate>> windows = new java.util.TreeMap<>();
        if (all.size() >= 12) {
            for (LocalDate end = last; ; end = end.minusYears(1)) {
                List<LocalDate> w = new ArrayList<>();
                for (int i = 11; i >= 0; i--) w.add(end.minusMonths(i));
                if (!have.containsAll(w)) break;
                windows.put(end.getYear(), w);
            }
        }
        if (windows.isEmpty()) {
            windows.put(last.getYear(), all);
            LocalDate first = all.get(0);
            partialLabel = all.size() == 1 ? fmt(first)
                    : fmt(first) + " to " + fmt(last) + " (" + all.size() + " months)";
            derivedNote = "The file has no MAT columns and fewer than 12 months; the " + all.size()
                    + " months are added up and shown as one period, " + partialLabel;
        } else {
            derivedNote = "The file has no MAT columns; MAT values were added up from the monthly columns for "
                    + windows.size() + " complete 12-month period(s) ending " + fmt(last);
        }
        matEndMonth = last.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH).toLowerCase(Locale.ROOT);
        java.util.Set<Measure> present = new java.util.LinkedHashSet<>();
        measures.forEach(c -> present.add(c.measure()));
        List<MeasureColumn> derived = new ArrayList<>();
        for (Measure ms : present) {
            windows.forEach((y, w) -> derived.add(new MeasureColumn(-1, "Derived " + ms.name().toLowerCase(Locale.ROOT) + " " + y,
                    true, y, null, ms, List.copyOf(w))));
        }
        measures.addAll(derived);
    }

    private static String fmt(LocalDate d) {
        return d.format(MON);
    }

    /** Set when annual values were added up from monthly columns. */
    public String derivedNote() {
        return derivedNote;
    }

    /** Label for a file with fewer than 12 months and no MAT columns, e.g. "Jan 2025 to Feb 2025 (2 months)". */
    public String partialLabel() {
        return partialLabel;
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
