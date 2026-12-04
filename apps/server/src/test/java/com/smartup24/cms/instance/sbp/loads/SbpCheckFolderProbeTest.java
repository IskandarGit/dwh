package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Refused;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Result;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViewBuilder.Texts;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Scan;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import java.io.InputStream;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A probe, not a check of the build: checks the rows of every sheet of every xlsx file of the folders a person names
 * and writes the counts, the rows that are not loaded with their reasons in words, the count of the link columns, the
 * sums against the total of the file and the source of the period — so the result can be compared with another
 * reading of the same files. A sheet is checked by every cut of it and, for the first cut, by every date column as
 * the source of the period. It runs only when asked:
 *
 * <pre>-Dsbp.probe.dirs=&lt;folder&gt;;&lt;folder&gt; -Dsbp.probe.books=&lt;books.json&gt; -Dsbp.probe.check=&lt;file.json&gt;</pre>
 *
 * The files stay where they are; nothing about them is kept in the repository.
 */
class SbpCheckFolderProbeTest {

    @Test
    @DisplayName("проверка строк всех листов всех файлов названных папок — в файл для сверки")
    void checkOfFolders() throws Exception {
        String dirs = System.getProperty("sbp.probe.dirs", "");
        String booksFile = System.getProperty("sbp.probe.books", "");
        String out = System.getProperty("sbp.probe.check", "");
        assumeTrue(
                !dirs.isBlank() && !booksFile.isBlank() && !out.isBlank(),
                "run with -Dsbp.probe.dirs, -Dsbp.probe.books and -Dsbp.probe.check");

        ObjectMapper mapper = new ObjectMapper();
        SbpBooks books = books(mapper.readTree(Files.readString(Path.of(booksFile), StandardCharsets.UTF_8)));
        Map<String, String> russian;
        try (InputStream dictionary = SbpCheckFolderProbeTest.class.getResourceAsStream("/i18n/ru.json")) {
            russian = mapper.readValue(dictionary, new TypeReference<Map<String, String>>() {});
        }
        Texts texts = new Texts(key -> russian.getOrDefault(key, key));
        SbpLoadSheetReader reader = new SbpLoadSheetReader(XlsxLimits.defaults());
        Map<String, Object> result = new LinkedHashMap<>();
        for (String dir : dirs.split(";")) {
            Path folder = Path.of(dir.strip());
            List<Path> files;
            try (Stream<Path> listed = Files.list(folder)) {
                files = listed.filter(SbpCheckFolderProbeTest::isWorkbook)
                        .sorted()
                        .toList();
            }
            for (Path file : files) {
                for (String sheet : reader.sheets(file)) {
                    String key = folder.getFileName() + "/" + file.getFileName() + " :: " + sheet;
                    result.put(key, probe(reader, file, sheet, books, texts));
                }
            }
        }
        Files.writeString(
                Path.of(out),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result),
                StandardCharsets.UTF_8);
        assertThat(result).as("no xlsx file in " + dirs).isNotEmpty();
    }

    private static Map<String, Object> probe(
            SbpLoadSheetReader reader, Path file, String sheetName, SbpBooks books, Texts texts) {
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
        Prepared prepared = SbpTotals.prepare(columns, sheet);
        Map<String, Object> variants = new LinkedHashMap<>();
        one.put("variants", variants);
        List<Column> loaded = SbpCheck.loaded(columns);
        if (loaded.isEmpty()) {
            boolean anyShown = columns.stream().anyMatch(column -> !column.hidden());
            variants.put("1:", Map.of("error", anyShown ? "all_calc" : "all_hidden"));
            return one;
        }
        int cuts = prepared.cuts().size();
        Result first = SbpCheck.check(columns, prepared.data(), cuts == 0 ? 0 : 1, null, books);
        variants.put("1:", variant(first, cuts == 0 ? 0 : 1, books, texts));
        for (int cut = 2; cut <= cuts; cut++) {
            variants.put(
                    cut + ":", variant(SbpCheck.check(columns, prepared.data(), cut, null, books), cut, books, texts));
        }
        for (Column column : loaded) {
            String letters = column.letters();
            if (column.role().equals(SbpColumns.ROLE_DATE)
                    && !letters.equals(first.period().selected())) {
                Result byDate = SbpCheck.check(columns, prepared.data(), cuts == 0 ? 0 : 1, letters, books);
                variants.put("1:" + letters, variant(byDate, cuts == 0 ? 0 : 1, books, texts));
            }
        }
        return one;
    }

    private static Map<String, Object> variant(Result result, int cut, SbpBooks books, Texts texts) {
        Map<String, Column> byLetters = new LinkedHashMap<>();
        for (Column column : result.columns()) {
            byLetters.put(column.letters(), column);
        }
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("period", result.period().selected());
        one.put("cut", cut);
        one.put("read", result.read());
        one.put("loaded", result.loaded());
        one.put("rejectedCount", result.refused().size());
        one.put("totals", result.totals().size());
        one.put("otherCuts", result.otherCuts());
        List<Map<String, Object>> rejected = new ArrayList<>();
        for (Refused refused : result.refused()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("n", refused.row().rowNo());
            row.put("why", refused.why().why());
            row.put("col", refused.why().col());
            row.put("text", texts.reject(refused.why(), byLetters, books));
            rejected.add(row);
        }
        one.put("rejected", rejected);
        one.put("links", result.links());
        one.put("totalCheck", result.totalCheck());
        List<String> dates = result.columns().stream()
                .filter(column -> column.role().equals(SbpColumns.ROLE_DATE))
                .map(Column::letters)
                .toList();
        one.put("dates", dates);
        return one;
    }

    static SbpBooks books(JsonNode list) {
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

    static boolean isWorkbook(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(file) && name.endsWith(".xlsx") && !name.startsWith("~$");
    }
}
