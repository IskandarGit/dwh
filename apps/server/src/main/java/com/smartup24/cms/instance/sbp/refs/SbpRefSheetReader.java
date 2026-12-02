package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.instance.common.xlsx.XlsxGuard;
import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ExcelReaderException;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.dhatim.fastexcel.reader.Sheet;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads one sheet of an xlsx workbook a person brought to fill a reference book. The first row that holds anything
 * is the header; the rows under it that hold anything are the data. Nothing is written anywhere: the sheet comes
 * back in memory. A file that is not a readable xlsx, or is out of the bounds of {@link XlsxLimits}, is refused.
 */
@Component
public class SbpRefSheetReader {

    private static final Logger log = LoggerFactory.getLogger(SbpRefSheetReader.class);

    /** Excel day numbers that are days of the calendar: 1900-01-01 .. 9999-12-31. */
    private static final BigDecimal LAST_DAY = BigDecimal.valueOf(2958465);

    private final XlsxLimits limits;

    public SbpRefSheetReader(XlsxLimits limits) {
        this.limits = limits;
    }

    /**
     * A cell that holds something.
     *
     * @param text the value as a person sees it; a whole number has no ".0" tail
     * @param isoDate for a numeric cell: the day it means if Excel shows it as a date
     */
    public record CellText(String text, @Nullable String isoDate) {}

    /** A data row: its number on the sheet (as Excel shows it) and its cells by column index; null — empty cell. */
    public record SheetRow(int rowNo, List<@Nullable CellText> cells) {

        public @Nullable CellText cell(int index) {
            return index >= 0 && index < cells.size() ? cells.get(index) : null;
        }
    }

    /**
     * @param sheets every sheet of the workbook, in its order
     * @param sheet the sheet that was read
     * @param headerRow the number of the header row on the sheet; 0 — the sheet is empty
     * @param header the header texts by column index; null — the header cell is empty
     */
    public record SheetData(
            List<String> sheets, String sheet, int headerRow, List<@Nullable String> header, List<SheetRow> rows) {}

    /**
     * @param sheetName the sheet to read; null or blank — the first one
     */
    public SheetData read(InputStream content, @Nullable String sheetName) {
        Path spooled = null;
        try {
            spooled = Files.createTempFile("sbp-ref-import-", ".xlsx");
            Files.copy(content, spooled, StandardCopyOption.REPLACE_EXISTING);
            XlsxGuard.check(spooled, limits);
            try (ReadableWorkbook book = new ReadableWorkbook(spooled.toFile())) {
                return read(book, sheetName);
            }
        } catch (XlsxGuard.Rejected outOfBounds) {
            log.warn("sbp_ref_import_out_of_bounds limit={}", outOfBounds.limit(), outOfBounds);
            throw SbpRefErrors.importRefused("import_unreadable", Map.of());
        } catch (IOException | ExcelReaderException unreadable) {
            log.warn("sbp_ref_import_unreadable", unreadable);
            throw SbpRefErrors.importRefused("import_unreadable", Map.of());
        } finally {
            deleteQuietly(spooled);
        }
    }

    private static SheetData read(ReadableWorkbook book, @Nullable String sheetName) throws IOException {
        List<Sheet> sheets = book.getSheets().toList();
        List<String> names = sheets.stream().map(Sheet::getName).toList();
        if (sheets.isEmpty()) {
            throw SbpRefErrors.importRefused("import_unreadable", Map.of());
        }
        Optional<Sheet> chosen = sheetName == null || sheetName.isBlank()
                ? Optional.of(sheets.getFirst())
                : sheets.stream().filter(s -> s.getName().equals(sheetName)).findFirst();
        Sheet sheet = chosen.orElseThrow(
                () -> SbpRefErrors.importRefused("import_sheet_missing", Map.of("sheet", String.valueOf(sheetName))));
        int headerRow = 0;
        List<@Nullable String> header = List.of();
        List<SheetRow> rows = new ArrayList<>();
        try (Stream<Row> fileRows = sheet.openStream()) {
            Iterator<Row> reader = fileRows.iterator();
            while (reader.hasNext()) {
                Row row = reader.next();
                List<@Nullable CellText> cells = cells(row);
                if (cells.stream().allMatch(c -> c == null)) {
                    continue;
                }
                if (headerRow == 0) {
                    headerRow = row.getRowNum();
                    header =
                            cells.stream().map(c -> c == null ? null : c.text()).toList();
                } else {
                    rows.add(new SheetRow(row.getRowNum(), cells));
                }
            }
        }
        return new SheetData(names, sheet.getName(), headerRow, header, rows);
    }

    private static List<@Nullable CellText> cells(Row row) {
        List<@Nullable CellText> cells = new ArrayList<>(row.getCellCount());
        for (int index = 0; index < row.getCellCount(); index++) {
            cells.add(cellText(row.getCell(index)));
        }
        return cells;
    }

    private static @Nullable CellText cellText(@Nullable Cell cell) {
        if (cell == null || cell.getType() == CellType.EMPTY) {
            return null;
        }
        String raw = cell.getType() == CellType.STRING ? cell.getText() : cell.getRawValue();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if (cell.getType() != CellType.NUMBER) {
            return new CellText(raw.strip(), null);
        }
        Optional<BigDecimal> number = number(raw);
        if (number.isEmpty()) {
            return new CellText(raw.strip(), null);
        }
        return new CellText(number.get().stripTrailingZeros().toPlainString(), isoDate(cell, number.get()));
    }

    private static Optional<BigDecimal> number(String raw) {
        try {
            return Optional.of(new BigDecimal(raw.strip()));
        } catch (NumberFormatException notNumber) {
            // The answer to the question asked: the cell is marked numeric but its text is not a number.
            return Optional.empty();
        }
    }

    /** The day behind an Excel day number; time of day is dropped. */
    private static @Nullable String isoDate(Cell cell, BigDecimal number) {
        if (number.compareTo(BigDecimal.ONE) < 0 || number.compareTo(LAST_DAY) > 0) {
            return null;
        }
        return cell.asDate().toLocalDate().toString();
    }

    private static void deleteQuietly(@Nullable Path spooled) {
        if (spooled == null) {
            return;
        }
        try {
            Files.deleteIfExists(spooled);
        } catch (IOException leftBehind) {
            log.warn("sbp_ref_import_spool_not_deleted path={}", spooled, leftBehind);
        }
    }
}
