package com.technoboost.common;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Streaming .xlsx builder used by every export. Each export carries a "About"
 * sheet with the source, filters, user and timestamp so a downloaded file can be
 * traced back to the data it came from (ALCOA+ "attributable / original").
 */
public final class XlsxWriter implements AutoCloseable {

    private final SXSSFWorkbook wb = new SXSSFWorkbook(500);
    private final CellStyle header;
    private final CellStyle money;
    private final CellStyle number;
    private final CellStyle pct;
    private final List<String[]> about = new ArrayList<>();

    public XlsxWriter() {
        wb.setCompressTempFiles(true);
        header = wb.createCellStyle();
        Font bold = wb.createFont();
        bold.setBold(true);
        bold.setColor(IndexedColors.WHITE.getIndex());
        header.setFont(bold);
        header.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        money = wb.createCellStyle();
        money.setDataFormat(wb.createDataFormat().getFormat("#,##0"));
        number = wb.createCellStyle();
        number.setDataFormat(wb.createDataFormat().getFormat("#,##0.##"));
        pct = wb.createCellStyle();
        pct.setDataFormat(wb.createDataFormat().getFormat("0.0%"));
    }

    public enum Fmt { TEXT, MONEY, NUMBER, PCT }

    public record Col(String key, String label, Fmt fmt, int width) {
        public static Col text(String key, String label) {
            return new Col(key, label, Fmt.TEXT, 22);
        }

        public static Col money(String key, String label) {
            return new Col(key, label, Fmt.MONEY, 16);
        }

        public static Col num(String key, String label) {
            return new Col(key, label, Fmt.NUMBER, 14);
        }

        public static Col pct(String key, String label) {
            return new Col(key, label, Fmt.PCT, 11);
        }
    }

    public XlsxWriter about(String key, Object value) {
        about.add(new String[]{key, value == null ? "" : String.valueOf(value)});
        return this;
    }

    public XlsxWriter sheet(String name, List<Col> cols, List<? extends Map<String, ?>> rows) {
        SXSSFSheet sh = wb.createSheet(safeName(name));
        Row h = sh.createRow(0);
        for (int c = 0; c < cols.size(); c++) {
            Cell cell = h.createCell(c);
            cell.setCellValue(cols.get(c).label());
            cell.setCellStyle(header);
            sh.setColumnWidth(c, Math.min(60, cols.get(c).width()) * 256);
        }
        sh.createFreezePane(0, 1);
        int r = 1;
        for (Map<String, ?> row : rows) {
            Row xr = sh.createRow(r++);
            for (int c = 0; c < cols.size(); c++) {
                write(xr.createCell(c), row.get(cols.get(c).key()), cols.get(c).fmt());
            }
        }
        if (!rows.isEmpty()) sh.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, r - 1, 0, cols.size() - 1));
        return this;
    }

    private void write(Cell cell, Object v, Fmt fmt) {
        if (v == null) return;
        if (v instanceof Number n) {
            cell.setCellValue(n instanceof BigDecimal bd ? bd.doubleValue() : n.doubleValue());
            switch (fmt) {
                case MONEY -> cell.setCellStyle(money);
                case PCT -> cell.setCellStyle(pct);
                case NUMBER -> cell.setCellStyle(number);
                default -> { }
            }
        } else if (v instanceof Boolean b) {
            cell.setCellValue(b ? "Yes" : "No");
        } else if (v instanceof LocalDate d) {
            cell.setCellValue(d.toString());
        } else if (v instanceof LocalDateTime t) {
            cell.setCellValue(t.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        } else if (v instanceof java.sql.Timestamp t) {
            cell.setCellValue(t.toLocalDateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        } else {
            String s = String.valueOf(v);
            // Neutralise spreadsheet formula injection from free-text fields.
            if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
            cell.setCellValue(s);
        }
    }

    public byte[] toBytes() throws IOException {
        if (!about.isEmpty()) {
            Sheet a = wb.createSheet("About");
            int r = 0;
            for (String[] kv : about) {
                Row row = a.createRow(r++);
                row.createCell(0).setCellValue(kv[0]);
                row.createCell(1).setCellValue(kv[1]);
            }
            a.setColumnWidth(0, 28 * 256);
            a.setColumnWidth(1, 90 * 256);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        return out.toByteArray();
    }

    private static String safeName(String n) {
        String s = n.replaceAll("[\\\\/?*\\[\\]:]", " ");
        return s.length() > 31 ? s.substring(0, 31) : s;
    }

    @Override
    public void close() {
        try {
            wb.close();
        } catch (IOException ignored) {
            // temp files are cleaned up by POI on JVM exit
        }
    }
}
