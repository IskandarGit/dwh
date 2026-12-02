package com.smartup24.cms.instance.sbp.loads;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Scan;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * A probe, not a check of the build: for every sheet of every xlsx file of the folders a person names it writes what
 * ties the loads of one form — the signature of the header, the places a row of a book is looked for in, the rows of
 * the books that fit, the keys the program would set by itself, and the columns the sheet gets from a memory that a
 * person changed (the first loaded column renamed, the last one left out, the first unnamed one taken in) — so the
 * result can be compared with another reading of the same files. It runs only when asked:
 *
 * <pre>-Dsbp.probe.dirs=&lt;folder&gt;;&lt;folder&gt; -Dsbp.probe.books=&lt;books.json&gt; -Dsbp.probe.forms=&lt;file.json&gt;</pre>
 *
 * The files stay where they are; nothing about them is kept in the repository.
 */
class SbpFormsFolderProbeTest {

    static final String RENAMED = "TEST ";

    @Test
    @DisplayName(
            "подпись шапки, «весь файл относится к» и память колонок всех листов всех файлов названных папок — в файл для сверки")
    void formsOfFolders() throws Exception {
        String dirs = System.getProperty("sbp.probe.dirs", "");
        String booksFile = System.getProperty("sbp.probe.books", "");
        String out = System.getProperty("sbp.probe.forms", "");
        assumeTrue(
                !dirs.isBlank() && !booksFile.isBlank() && !out.isBlank(),
                "run with -Dsbp.probe.dirs, -Dsbp.probe.books and -Dsbp.probe.forms");

        ObjectMapper mapper = new ObjectMapper();
        SbpBooks books = SbpCheckFolderProbeTest.books(
                mapper.readTree(Files.readString(Path.of(booksFile), StandardCharsets.UTF_8)));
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
                    result.put(key, probe(reader, file, sheet, books));
                }
            }
        }
        Files.writeString(
                Path.of(out),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result),
                StandardCharsets.UTF_8);
        assertThat(result).as("no xlsx file in " + dirs).isNotEmpty();
    }

    private static Map<String, Object> probe(SbpLoadSheetReader reader, Path file, String sheetName, SbpBooks books) {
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
        List<Column> loaded = SbpCheck.loaded(columns);
        one.put("signature", SbpLoadForms.sha256(SbpColumns.signature(sheet)));
        if (loaded.isEmpty()) {
            one.put("nothing", true);
            return one;
        }
        List<SbpFileKeys.Place> places =
                SbpFileKeys.places(file.getFileName().toString(), sheetName, loaded, sheet.above());
        one.put(
                "places",
                places.stream()
                        .map(place -> List.of(place.where(), place.text()))
                        .toList());
        List<Candidate> candidates = SbpFileKeys.candidates(places, books);
        one.put(
                "candidates",
                candidates.stream().map(SbpFormsFolderProbeTest::line).toList());
        one.put(
                "keys",
                SbpFileKeys.guess(loaded, candidates, Set.of(), books).stream()
                        .map(SbpFormsFolderProbeTest::line)
                        .toList());

        List<Column> memo = changed(columns);
        one.put("memoSignature", SbpLoadForms.sha256(SbpColumns.signature(memo)));
        List<Map<String, Object>> remembered = new ArrayList<>();
        for (Column column : SbpColumns.guess(sheet, books, memo)) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("letters", column.letters());
            line.put("role", column.role());
            line.put("name", column.junk() == null ? column.name() : "");
            line.put("hidden", column.hidden());
            line.put("by", column.link() ? column.by() : null);
            line.put("req", column.link() && !column.hidden() ? column.req() : null);
            line.put("fb", column.fb());
            line.put("unit", column.unit());
            line.put(
                    "formula",
                    column.formula() == null ? null : column.formula().kind());
            remembered.add(line);
        }
        one.put("remembered", remembered);
        return one;
    }

    private static List<Object> line(Candidate candidate) {
        return List.of(candidate.bookId(), candidate.code(), candidate.where());
    }

    /** What a person might leave: the first loaded column renamed, the last one left out, the first unnamed one in. */
    private static List<Column> changed(List<Column> columns) {
        int first = -1;
        int last = -1;
        int unnamed = -1;
        for (int at = 0; at < columns.size(); at++) {
            Column column = columns.get(at);
            if (column.junk() != null) {
                unnamed = unnamed < 0 ? at : unnamed;
            } else if (!column.hidden()) {
                first = first < 0 ? at : first;
                last = at;
            }
        }
        List<Column> changed = new ArrayList<>(columns);
        if (first >= 0) {
            Column column = columns.get(first);
            changed.set(first, with(column, RENAMED + column.letters(), column.hidden()));
        }
        if (last >= 0 && last != first) {
            changed.set(last, with(columns.get(last), columns.get(last).name(), true));
        }
        if (unnamed >= 0) {
            changed.set(unnamed, with(columns.get(unnamed), columns.get(unnamed).name(), false));
        }
        return changed;
    }

    private static Column with(Column column, String name, boolean hidden) {
        return new Column(
                column.index(),
                column.letters(),
                column.fileName(),
                name,
                column.examples(),
                column.role(),
                hidden,
                column.formula(),
                column.note(),
                column.formulaSheets(),
                column.by(),
                column.req(),
                column.reqSet(),
                column.unit(),
                column.fb(),
                column.fbAuto(),
                column.fbSet(),
                column.sibling(),
                column.junk(),
                column.kind());
    }
}
