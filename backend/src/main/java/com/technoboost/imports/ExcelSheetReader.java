package com.technoboost.imports;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Streaming (SAX) reader for large .xlsx files: memory use is independent of the
 * sheet size. Numeric cells are returned as plain decimal strings (no Excel
 * display formatting) and formula cells return their cached result.
 */
public final class ExcelSheetReader {

    public interface RowHandler {
        /** @return false to stop reading this sheet */
        boolean row(int rowNumber, Map<Integer, String> cells);
    }

    public record SheetInfo(String name, int index) {
    }

    private ExcelSheetReader() {
    }

    /** Lists all sheets (name + position), including hidden ones. */
    public static List<SheetInfo> sheets(Path file) throws Exception {
        List<SheetInfo> list = new ArrayList<>();
        try (OPCPackage pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
            XSSFReader reader = new XSSFReader(pkg);
            XSSFReader.SheetIterator it = (XSSFReader.SheetIterator) reader.getSheetsData();
            int i = 0;
            while (it.hasNext()) {
                try (InputStream ignored = it.next()) {
                    list.add(new SheetInfo(it.getSheetName(), i++));
                }
            }
        }
        return list;
    }

    /** Streams every row of the sheet at {@code sheetIndex}; row numbers are 1-based like Excel. */
    public static void read(Path file, int sheetIndex, RowHandler handler) throws Exception {
        try (OPCPackage pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
            XSSFReader reader = new XSSFReader(pkg);
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg);
            StylesTable styles = reader.getStylesTable();
            XSSFReader.SheetIterator it = (XSSFReader.SheetIterator) reader.getSheetsData();
            int i = 0;
            while (it.hasNext()) {
                try (InputStream sheet = it.next()) {
                    if (i++ != sheetIndex) continue;
                    XMLReader parser = XMLHelper.newXMLReader();
                    parser.setContentHandler(new XSSFSheetXMLHandler(styles, null, strings,
                            new Collector(handler), new RawNumberFormatter(), false));
                    try {
                        parser.parse(new InputSource(sheet));
                    } catch (StopReading ignored) {
                        // handler asked to stop
                    }
                    return;
                }
            }
        }
    }

    private static final class StopReading extends RuntimeException {
        StopReading() {
            super(null, null, false, false);
        }
    }

    private static final class Collector implements XSSFSheetXMLHandler.SheetContentsHandler {
        private final RowHandler handler;
        private Map<Integer, String> current;

        Collector(RowHandler handler) {
            this.handler = handler;
        }

        @Override
        public void startRow(int rowNum) {
            current = new HashMap<>();
        }

        @Override
        public void endRow(int rowNum) {
            if (!handler.row(rowNum + 1, current)) throw new StopReading();
        }

        @Override
        public void cell(String ref, String value, XSSFComment comment) {
            if (ref == null || value == null) return;
            current.put((int) new CellReference(ref).getCol(), value);
        }

        @Override
        public void headerFooter(String text, boolean isHeader, String tagName) {
        }
    }

    /** Returns numbers as plain decimals instead of Excel's display format (avoids rounding / scientific notation). */
    private static final class RawNumberFormatter extends DataFormatter {
        @Override
        public String formatRawCellContents(double value, int formatIndex, String formatString) {
            return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        }

        @Override
        public String formatRawCellContents(double value, int formatIndex, String formatString, boolean use1904) {
            return formatRawCellContents(value, formatIndex, formatString);
        }
    }
}
