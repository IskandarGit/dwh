package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.xlsx.XlsxGuard;
import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ExcelReaderException;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.ReadingOptions;
import org.dhatim.fastexcel.reader.Row;
import org.dhatim.fastexcel.reader.Sheet;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads a sheet of a data file a person brought. The file is only read. The first rows of the sheet are kept as
 * they are — the header is looked for and shown there; the rows below are only counted, column by column.
 */
@Component
public class SbpLoadSheetReader {

    private static final Logger log = LoggerFactory.getLogger(SbpLoadSheetReader.class);

    /** The rows kept in memory: where a header may be, and the rows the screen shows under the lowest header. */
    static final int WINDOW_ROWS = SbpPref.HEADER_WINDOW_ROWS + SbpPref.GRID_DATA_ROWS;

    /** Excel day numbers that are days of the calendar: 1900-01-01 .. 9999-12-31. */
    private static final BigDecimal LAST_DAY = BigDecimal.valueOf(2958465);

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Parts of a number format that are not its letters: quoted text, colours and conditions, escaped characters. */
    private static final Pattern FORMAT_NOISE = Pattern.compile("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\.");

    private static final Pattern DATE_LETTERS = Pattern.compile("[dmyhs]");

    /** A formula names another sheet: 'Sheet name'!A1 or Sheet!A1. */
    private static final Pattern OTHER_SHEET =
            Pattern.compile("(?:'([^']+)'|([^\\s!'\"(),:;+\\-*/=<>&]+))!");

    /** What a formula that failed shows in its cell: such a cell counts as empty. */
    private static final java.util.Set<String> FORMULA_ERRORS = java.util.Set.of(
            "#DIV/0!", "#N/A", "#NAME?", "#NULL!", "#NUM!", "#REF!", "#VALUE!", "#GETTING_DATA");

    /** Day 0 of Excel. */
    private static final LocalDate DAY_ZERO = LocalDate.of(1899, 12, 30);

    /** The number formats of the cells are read too: a date is told from a number only by its format. */
    private static final ReadingOptions WITH_FORMATS = new ReadingOptions(true, false);

    private final XlsxLimits limits;

    public SbpLoadSheetReader(XlsxLimits limits) {
        this.limits = limits;
    }

    /** The file is not a workbook that can be read, or is out of the bounds of {@link XlsxLimits}. */
    public static final class Unreadable extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Unreadable(Throwable cause) {
            super(cause);
        }
    }

    /** The workbook has no sheet of this name. */
    public static final class SheetMissing extends RuntimeException {
        private static final long serialVersionUID = 1L;

        SheetMissing(String sheet) {
            super(sheet);
        }
    }

    /**
     * What a column holds under the header.
     *
     * @param filled how many rows hold a value in it
     * @param examples its first different values, at most {@link SbpPref#COLUMN_EXAMPLES}
     */
    public record ColumnStat(int filled, List<String> examples) {}

    /**
     * @param window the first rows of the sheet: index 0 is row 1 of Excel; a row that holds nothing is empty
     * @param merges the merged areas that start within the window
     * @param lastRow the number of the last row that holds anything; 0 — the sheet is empty
     * @param width how many columns the sheet takes: the last column that holds anything, plus one
     * @param dataRows with a header given: how many rows under it hold anything from its first column on
     * @param stats with a header given: the columns under it that hold anything, by column index
     */
    public record Scan(
            List<List<@Nullable Cell>> window,
            List<Merge> merges,
            int lastRow,
            int width,
            int dataRows,
            Map<Integer, ColumnStat> stats) {}

    /** The names of the sheets of the workbook, in its order. */
    public List<String> sheets(Path file) {
        try {
            XlsxGuard.check(file, limits);
            try (ReadableWorkbook book = new ReadableWorkbook(file.toFile())) {
                return book.getSheets().map(Sheet::getName).toList();
            }
        } catch (XlsxGuard.Rejected | IOException | ExcelReaderException unreadable) {
            log.warn("sbp_load_unreadable", unreadable);
            throw new Unreadable(unreadable);
        }
    }

    /**
     * @param header the place of the header; null — only the window and the size of the sheet are wanted
     */
    public Scan scan(Path file, String sheetName, @Nullable Header header) {
        try (ReadableWorkbook book = new ReadableWorkbook(file.toFile(), WITH_FORMATS)) {
            Sheet sheet = book.getSheets()
                    .filter(one -> one.getName().equals(sheetName))
                    .findFirst()
                    .orElseThrow(() -> new SheetMissing(sheetName));
            Counter counter = new Counter(header);
            try (Stream<Row> rows = sheet.openStream()) {
                Iterator<Row> reader = rows.iterator();
                while (reader.hasNext()) {
                    Row row = reader.next();
                    counter.take(row.getRowNum(), cells(row));
                }
            }
            List<Merge> merges = SbpSheetMerges.read(file, sheet.getId(), WINDOW_ROWS);
            return counter.scan(merges);
        } catch (IOException | ExcelReaderException unreadable) {
            log.warn("sbp_load_sheet_unreadable", unreadable);
            throw new Unreadable(unreadable);
        }
    }

    /**
     * What the formulas of a column say.
     *
     * @param count how many cells of the column hold a formula
     * @param other how many of them take their value from another sheet
     * @param sheets the sheets those formulas name, in the order they are met
     */
    public record FormulaStat(int count, int other, List<String> sheets) {}

    /**
     * A whole sheet in memory.
     *
     * @param rows every row down to the last one that holds anything: index 0 is row 1 of Excel
     * @param merges every merged area of the sheet
     * @param formulas the columns that hold formulas, by column index
     */
    public record Full(
            List<List<@Nullable Cell>> rows, List<Merge> merges, Map<Integer, FormulaStat> formulas) {}

    /** Reads the whole sheet: what the columns hold is told by all of its rows. */
    public Full full(Path file, String sheetName) {
        try (ReadableWorkbook book = new ReadableWorkbook(file.toFile(), WITH_FORMATS)) {
            Sheet sheet = book.getSheets()
                    .filter(one -> one.getName().equals(sheetName))
                    .findFirst()
                    .orElseThrow(() -> new SheetMissing(sheetName));
            List<List<@Nullable Cell>> all = new ArrayList<>();
            Map<Integer, FormulaCount> formulas = new LinkedHashMap<>();
            try (Stream<Row> rows = sheet.openStream()) {
                Iterator<Row> reader = rows.iterator();
                while (reader.hasNext()) {
                    Row row = reader.next();
                    countFormulas(row, formulas);
                    List<@Nullable Cell> cells = cells(row);
                    int last = cells.size();
                    while (last > 0 && cells.get(last - 1) == null) {
                        last--;
                    }
                    if (last == 0) {
                        continue;
                    }
                    while (all.size() < row.getRowNum() - 1) {
                        all.add(List.of());
                    }
                    all.add(new ArrayList<>(cells.subList(0, last)));
                }
            }
            Map<Integer, FormulaStat> stats = new LinkedHashMap<>();
            formulas.forEach((column, count) ->
                    stats.put(column, new FormulaStat(count.count, count.other, List.copyOf(count.sheets))));
            return new Full(all, SbpSheetMerges.read(file, sheet.getId(), Integer.MAX_VALUE), stats);
        } catch (IOException | ExcelReaderException unreadable) {
            log.warn("sbp_load_sheet_unreadable", unreadable);
            throw new Unreadable(unreadable);
        }
    }

    private static final class FormulaCount {
        private int count;
        private int other;
        private final List<String> sheets = new ArrayList<>();
    }

    private static void countFormulas(Row row, Map<Integer, FormulaCount> formulas) {
        for (int index = 0; index < row.getCellCount(); index++) {
            org.dhatim.fastexcel.reader.Cell cell = row.getCell(index);
            String formula = cell == null ? null : cell.getFormula();
            if (formula == null || formula.isEmpty()) {
                continue;
            }
            FormulaCount count = formulas.computeIfAbsent(index, key -> new FormulaCount());
            count.count++;
            Matcher sheet = OTHER_SHEET.matcher(formula);
            if (sheet.find()) {
                count.other++;
                String name = sheet.group(1) != null ? sheet.group(1) : sheet.group(2);
                if (!count.sheets.contains(name)) {
                    count.sheets.add(name);
                }
            }
        }
    }

    /** Gathers the window and the counts while the rows go by. */
    private static final class Counter {

        private final @Nullable Header header;
        private final List<List<@Nullable Cell>> window = new ArrayList<>();
        private final Map<Integer, Integer> filled = new LinkedHashMap<>();
        private final Map<Integer, List<String>> examples = new LinkedHashMap<>();
        private int lastRow;
        private int width;
        private int dataRows;

        Counter(@Nullable Header header) {
            this.header = header;
        }

        void take(int rowNo, List<@Nullable Cell> cells) {
            int last = cells.size();
            while (last > 0 && cells.get(last - 1) == null) {
                last--;
            }
            if (last == 0) {
                return;
            }
            lastRow = Math.max(lastRow, rowNo);
            width = Math.max(width, last);
            if (rowNo <= WINDOW_ROWS) {
                while (window.size() < rowNo - 1) {
                    window.add(List.of());
                }
                window.add(new ArrayList<>(cells.subList(0, last)));
            }
            Header place = header;
            if (place == null || rowNo - 1 <= place.bottom()) {
                return;
            }
            boolean data = false;
            for (int column = place.left(); column < last; column++) {
                Cell cell = cells.get(column);
                if (cell == null) {
                    continue;
                }
                data = true;
                filled.merge(column, 1, Integer::sum);
                List<String> seen = examples.computeIfAbsent(column, key -> new ArrayList<>());
                if (seen.size() < SbpPref.COLUMN_EXAMPLES && !seen.contains(cell.text())) {
                    seen.add(cell.text());
                }
            }
            if (data) {
                dataRows++;
            }
        }

        Scan scan(List<Merge> merges) {
            Map<Integer, ColumnStat> stats = new LinkedHashMap<>();
            filled.forEach((column, count) ->
                    stats.put(column, new ColumnStat(count, List.copyOf(examples.getOrDefault(column, List.of())))));
            return new Scan(window, merges, lastRow, width, dataRows, stats);
        }
    }

    private static List<@Nullable Cell> cells(Row row) {
        List<@Nullable Cell> cells = new ArrayList<>(row.getCellCount());
        for (int index = 0; index < row.getCellCount(); index++) {
            cells.add(cell(row.getCell(index)));
        }
        return cells;
    }

    /** A cell with a formula error counts as empty; a formula counts as what it gives. */
    private static @Nullable Cell cell(org.dhatim.fastexcel.reader.@Nullable Cell cell) {
        if (cell == null || cell.getType() == CellType.EMPTY || cell.getType() == CellType.ERROR) {
            return null;
        }
        boolean numeric = cell.getType() == CellType.NUMBER
                || (cell.getType() == CellType.FORMULA && cell.getValue() instanceof BigDecimal);
        if (!numeric) {
            String text = cell.getType() == CellType.BOOLEAN ? cell.getRawValue() : cell.getText();
            if (cell.getType() == CellType.FORMULA && text != null && FORMULA_ERRORS.contains(text.strip())) {
                return null;
            }
            return text == null || SbpText.blank(text) ? null : new Cell(SbpText.trim(text), false);
        }
        String raw = cell.getRawValue();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        BigDecimal number;
        try {
            number = new BigDecimal(raw.strip());
        } catch (NumberFormatException notNumber) {
            // The answer to the question asked: the cell is marked numeric but its text is not a number.
            return new Cell(raw.strip(), false);
        }
        if (shownAsDate(cell) && number.compareTo(BigDecimal.ONE) >= 0 && number.compareTo(LAST_DAY) <= 0) {
            return new Cell(DAY_ZERO.plusDays(number.longValue()).format(DAY), true);
        }
        return new Cell(SbpText.number(number.doubleValue()), true);
    }

    /** Excel shows the number as a date: a built-in date format, or a format of its own with date letters. */
    private static boolean shownAsDate(org.dhatim.fastexcel.reader.Cell cell) {
        Integer id = cell.getDataFormatId();
        if (id != null && ((id >= 14 && id <= 22) || (id >= 45 && id <= 47))) {
            return true;
        }
        String format = cell.getDataFormatString();
        if (format == null || format.isBlank() || "General".equalsIgnoreCase(format)) {
            return false;
        }
        String letters = FORMAT_NOISE.matcher(format.toLowerCase(Locale.ROOT)).replaceAll("");
        return DATE_LETTERS.matcher(letters).find();
    }
}
