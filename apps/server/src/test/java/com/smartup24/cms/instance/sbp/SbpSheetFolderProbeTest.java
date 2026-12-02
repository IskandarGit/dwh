package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpHeaderGuess;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Scan;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A probe, not a check of the build: reads every sheet of every xlsx file of the folders a person names and writes
 * where the header is found and what the columns are called, so the result can be compared with another reading of
 * the same files. It runs only when asked:
 *
 * <pre>-Dsbp.probe.dirs=&lt;folder&gt;;&lt;folder&gt; -Dsbp.probe.out=&lt;file.json&gt;</pre>
 *
 * The files stay where they are; nothing about them is kept in the repository.
 */
class SbpSheetFolderProbeTest {

    @Test
    @DisplayName("шапки всех листов всех файлов названных папок — в файл для сверки")
    void headersOfFolders() throws Exception {
        String dirs = System.getProperty("sbp.probe.dirs", "");
        String out = System.getProperty("sbp.probe.out", "");
        assumeTrue(!dirs.isBlank() && !out.isBlank(), "run with -Dsbp.probe.dirs and -Dsbp.probe.out");

        SbpLoadSheetReader reader = new SbpLoadSheetReader(XlsxLimits.defaults());
        Map<String, Object> result = new LinkedHashMap<>();
        for (String dir : dirs.split(";")) {
            Path folder = Path.of(dir.strip());
            List<Path> files;
            try (Stream<Path> listed = Files.list(folder)) {
                files = listed.filter(SbpSheetFolderProbeTest::isWorkbook)
                        .sorted()
                        .toList();
            }
            for (Path file : files) {
                for (String sheet : reader.sheets(file)) {
                    String key = folder.getFileName() + "/" + file.getFileName() + " :: " + sheet;
                    result.put(key, probe(reader, file, sheet));
                }
            }
        }
        Files.writeString(
                Path.of(out),
                new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(result),
                StandardCharsets.UTF_8);
        assertThat(result).as("no xlsx file in " + dirs).isNotEmpty();
    }

    private static Map<String, Object> probe(SbpLoadSheetReader reader, Path file, String sheet) {
        Scan scan = reader.scan(file, sheet, null);
        List<List<Cell>> head = scan.window();
        Header header = SbpHeaderGuess.guess(head, scan.merges());
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("lastRow", scan.lastRow());
        if (header == null) {
            one.put("header", null);
            one.put("names", List.of());
            return one;
        }
        one.put("header", List.of(header.top() + 1, header.bottom() + 1, header.left()));
        one.put("names", new ArrayList<>(SbpHeaderGuess.names(head, scan.merges(), header)));
        return one;
    }

    /**
     * The same for the step "what every column holds": the guessed columns, the rows of totals and the cuts of every
     * sheet. The reference books come from a file, as another program keeps them:
     *
     * <pre>-Dsbp.probe.dirs=... -Dsbp.probe.books=&lt;books.json&gt; -Dsbp.probe.columns=&lt;file.json&gt;</pre>
     */
    @Test
    @DisplayName("разметка колонок всех листов всех файлов названных папок — в файл для сверки")
    void columnsOfFolders() throws Exception {
        String dirs = System.getProperty("sbp.probe.dirs", "");
        String booksFile = System.getProperty("sbp.probe.books", "");
        String out = System.getProperty("sbp.probe.columns", "");
        assumeTrue(
                !dirs.isBlank() && !booksFile.isBlank() && !out.isBlank(),
                "run with -Dsbp.probe.dirs, -Dsbp.probe.books and -Dsbp.probe.columns");

        ObjectMapper mapper = new ObjectMapper();
        SbpBooks books = books(mapper.readTree(Files.readString(Path.of(booksFile), StandardCharsets.UTF_8)));
        SbpLoadSheetReader reader = new SbpLoadSheetReader(XlsxLimits.defaults());
        Map<String, Object> result = new LinkedHashMap<>();
        for (String dir : dirs.split(";")) {
            Path folder = Path.of(dir.strip());
            List<Path> files;
            try (Stream<Path> listed = Files.list(folder)) {
                files = listed.filter(SbpSheetFolderProbeTest::isWorkbook)
                        .sorted()
                        .toList();
            }
            for (Path file : files) {
                for (String sheet : reader.sheets(file)) {
                    String key = folder.getFileName() + "/" + file.getFileName() + " :: " + sheet;
                    result.put(key, probeColumns(reader, file, sheet, books));
                }
            }
        }
        Files.writeString(
                Path.of(out),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result),
                StandardCharsets.UTF_8);
        assertThat(result).as("no xlsx file in " + dirs).isNotEmpty();
    }

    private static Map<String, Object> probeColumns(
            SbpLoadSheetReader reader, Path file, String sheetName, SbpBooks books) {
        Scan scan = reader.scan(file, sheetName, null);
        Header header = SbpHeaderGuess.guess(scan.window(), scan.merges());
        Map<String, Object> one = new LinkedHashMap<>();
        if (header == null) {
            one.put("header", null);
            return one;
        }
        one.put("header", List.of(header.top() + 1, header.bottom() + 1, header.left()));
        Sheet sheet = Sheet.of(reader.full(file, sheetName), header);
        List<Column> columns = SbpColumns.guess(sheet, books);
        List<Map<String, Object>> shown = new ArrayList<>();
        for (Column column : columns) {
            Map<String, Object> col = new LinkedHashMap<>();
            col.put("letters", column.letters());
            col.put("fileName", column.junk() == null ? column.fileName() : "");
            col.put("role", roleWithBookName(column.role(), books));
            col.put("hidden", column.hidden());
            col.put("formula", column.role().equals(SbpColumns.ROLE_CALC) ? column.formula() : null);
            col.put("by", column.link() ? column.by() : null);
            col.put("req", column.link() && !column.hidden() ? column.req() : null);
            col.put("fb", column.fb());
            col.put("note", column.note());
            col.put("sibling", column.sibling());
            col.put("formulaSheets", column.formulaSheets());
            col.put("junk", column.junk());
            col.put("examples", column.examples());
            shown.add(col);
        }
        one.put("columns", shown);
        Prepared prepared = SbpTotals.prepare(columns, sheet);
        one.put("dataRows", prepared.rows());
        one.put("totals", prepared.totals());
        one.put("cuts", prepared.cuts());
        return one;
    }

    private static String roleWithBookName(String role, SbpBooks books) {
        Target target = Target.of(role);
        Book book = target == null ? null : books.book(target.bookId());
        return book == null ? role : "ref:" + book.name();
    }

    private static SbpBooks books(JsonNode list) {
        List<Book> books = new ArrayList<>();
        for (JsonNode ref : list) {
            List<BookCol> cols = new ArrayList<>();
            for (JsonNode col : ref.get("cols")) {
                String type = col.get("type").asString();
                Kind kind = type.equals("text") ? Kind.TEXT : type.equals("ref") ? Kind.REF : Kind.OTHER;
                JsonNode target = col.get("refId");
                cols.add(new BookCol(
                        col.get("id").asString(),
                        col.get("name").asString(),
                        kind,
                        target == null || target.isNull() ? null : target.asLong()));
            }
            List<BookRow> rows = new ArrayList<>();
            for (JsonNode row : ref.get("rows")) {
                Map<String, String> vals = new LinkedHashMap<>();
                for (Map.Entry<String, JsonNode> value : row.get("vals").properties()) {
                    if (!value.getValue().isNull()) {
                        vals.put(value.getKey(), value.getValue().asString());
                    }
                }
                rows.add(new BookRow(row.get("code").asString(), row.get("name").asString(), vals));
            }
            books.add(new Book(
                    ref.get("id").asLong(),
                    ref.get("name").asString(),
                    ref.get("codeLen").asInt(),
                    "",
                    false,
                    cols,
                    rows,
                    List.of()));
        }
        return new SbpBooks(books);
    }

    private static boolean isWorkbook(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(file) && name.endsWith(".xlsx") && !name.startsWith("~$");
    }
}
