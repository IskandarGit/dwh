package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * What the checks of reports share: a sheet of a file read with the columns a person would leave, a load made of
 * it without a database, and the words of reports in Russian.
 */
final class SbpReportFixtures {

    private static final SbpLoadSheetReader READER = new SbpLoadSheetReader(XlsxLimits.defaults());

    private SbpReportFixtures() {}

    /**
     * What a person leaves in a column of a sheet.
     *
     * @param role "num", "date", "id", "text" or "ref:&lt;book&gt;[:&lt;role&gt;]"
     * @param by a link: "code" or "name"
     * @param req a link: a row with an empty cell is not loaded
     * @param fb a link: the letters of the spare column; empty — none
     * @param links a link: the books further on a person tied the file to through the book of the column
     */
    record Left(String role, @Nullable String name, String by, boolean req, String fb, int unit, List<Link> links) {

        Left(String role, @Nullable String name, String by, boolean req, String fb, int unit) {
            this(role, name, by, req, fb, unit, List.of());
        }

        /** The same column tied further on, as a person marks the links on the page of the file. */
        Left tied(Link... further) {
            return new Left(role, name, by, req, fb, unit, List.of(further));
        }

        static Left of(String role) {
            return new Left(role, null, SbpColumns.BY_CODE, true, "", 1);
        }

        static Left link(long bookId, String by, boolean req) {
            return new Left(SbpColumns.ROLE_REF + bookId, null, by, req, "", 1);
        }
    }

    /** A sheet read by the columns a person left: the columns and the rows under the header. */
    record Read(List<Column> columns, List<Row> rows) {}

    /** A load without a database, with its rows. */
    record Loaded(Source source, List<Row> rows) {}

    /** Reads a sheet; a column that is not in {@code left} is not loaded. */
    static Read read(Path file, String sheetName, Header header, Map<String, Left> left, SbpBooks books) {
        Sheet sheet = Sheet.of(READER.full(file, sheetName), header);
        Map<String, Left> wanted = new HashMap<>(left);
        List<Column> columns = new ArrayList<>();
        for (Column guessed : SbpColumns.guess(sheet, books)) {
            columns.add(as(guessed, wanted.remove(guessed.letters())));
        }
        if (!wanted.isEmpty()) {
            throw new IllegalArgumentException("The sheet " + sheetName + " has no columns " + wanted.keySet());
        }
        return new Read(columns, SbpTotals.prepare(columns, sheet).data());
    }

    /** A column as a person leaves it; null — not loaded. */
    static Column as(Column guessed, @Nullable Left left) {
        boolean loaded = left != null;
        String role = loaded ? left.role() : guessed.role();
        boolean link = role.startsWith(SbpColumns.ROLE_REF);
        String fb = loaded ? left.fb() : "";
        Column column = new Column(
                guessed.index(),
                guessed.letters(),
                guessed.fileName(),
                loaded && left.name() != null ? left.name() : guessed.name(),
                guessed.examples(),
                role,
                !loaded,
                guessed.formula(),
                guessed.note(),
                guessed.formulaSheets(),
                loaded && link ? left.by() : guessed.by(),
                loaded && link ? Boolean.valueOf(left.req()) : guessed.req(),
                loaded || guessed.reqSet(),
                loaded ? left.unit() : guessed.unit(),
                fb,
                false,
                !fb.isEmpty(),
                guessed.sibling(),
                guessed.junk(),
                guessed.kind());
        return loaded && link && !left.links().isEmpty() ? column.linked(role, left.links()) : column;
    }

    /**
     * A loaded load made of a sheet.
     *
     * @param formNo the form of the load: loads of one form shadow each other by periods
     * @param periodSource "header", "load" or the letters of a date column; null — as the program chooses
     */
    static Loaded load(
            long id,
            String fileName,
            String sheetName,
            Header header,
            Read read,
            Instant when,
            long formNo,
            @Nullable String periodSource,
            List<Key> keys,
            SbpBooks books) {
        Load load = new Load(
                id,
                SbpLoadRepository.STATUS_LOADED,
                null,
                fileName,
                "",
                0,
                List.of(sheetName),
                sheetName,
                header,
                when,
                read.columns(),
                null,
                periodSource,
                List.of(),
                formNo,
                null,
                null,
                false,
                List.of(),
                when,
                0L);
        return new Loaded(Source.of(load, keys, books), read.rows());
    }

    /** Everything a report is counted from, out of loads given the newest first. */
    static Snapshot snapshot(SbpBooks books, List<Loaded> loads) {
        List<Source> sources = new ArrayList<>();
        Map<Long, List<Row>> rowsOf = new HashMap<>();
        for (Loaded loaded : loads) {
            sources.add(loaded.source());
            rowsOf.put(loaded.source().id(), loaded.rows());
        }
        return Snapshot.of("test", "test", books, sources, rowsOf, ZoneOffset.UTC);
    }

    /** The words of reports in Russian, as the application ships them. */
    static SbpReportTexts russian() {
        try (InputStream dictionary = SbpReportFixtures.class.getResourceAsStream("/i18n/ru.json")) {
            Map<String, String> words = new ObjectMapper().readValue(dictionary, new TypeReference<>() {});
            return SbpReportTexts.of(words, "ru");
        } catch (java.io.IOException unreadable) {
            throw new java.io.UncheckedIOException("The Russian dictionary cannot be read", unreadable);
        }
    }
}
