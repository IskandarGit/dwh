package com.smartup24.cms.instance.sbp.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumns;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.ExplainPart;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.ExplainRow;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Result;
import com.smartup24.cms.instance.sbp.reports.SbpReportParts.Use;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Field;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Filter;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Value;
import com.smartup24.cms.instance.sbp.reports.SbpReportViews.FieldView;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A probe, not a check of the build: it counts again the reports another reading of the same files recorded — the
 * reference books, the loads (file, sheet, header, columns as a person left them, cut, period, what the whole file
 * belongs to) and the layout of every report — and writes what the server counts, so the two can be compared number
 * by number. It runs only when asked:
 *
 * <pre>-Dsbp.probe.rec=&lt;folder of the record&gt; -Dsbp.probe.out=&lt;file.json&gt;</pre>
 *
 * The files stay where they are; nothing about them is kept in the repository.
 */
class SbpReportReplayProbeTest {

    private static final int EXPLAIN_ROWS = 5;

    private final ObjectMapper mapper = new ObjectMapper();
    private final SbpLoadSheetReader reader = new SbpLoadSheetReader(XlsxLimits.defaults());
    private final Map<String, SbpBooks> booksByFile = new HashMap<>();
    private final Map<String, Snapshot> snapshots = new HashMap<>();
    private final Map<String, Map<String, Object>> loadNotes = new HashMap<>();
    private final Map<String, Read> reads = new HashMap<>();

    /** A sheet read by the columns a record names: the columns and the rows under the header. */
    private record Read(List<Column> columns, List<Row> rows) {}

    @Test
    @DisplayName("записанные отчёты считаются заново по тем же файлам — результат в файл для сверки")
    void replaysRecordedReports() throws Exception {
        String rec = System.getProperty("sbp.probe.rec", "");
        String out = System.getProperty("sbp.probe.out", "");
        assumeTrue(!rec.isBlank() && !out.isBlank(), "run with -Dsbp.probe.rec and -Dsbp.probe.out");

        Path folder = Path.of(rec);
        SbpReportTexts texts;
        try (InputStream dictionary = SbpReportReplayProbeTest.class.getResourceAsStream("/i18n/ru.json")) {
            texts = SbpReportTexts.of(mapper.readValue(dictionary, new TypeReference<Map<String, String>>() {}), "ru");
        }
        List<Path> files;
        try (Stream<Path> listed = Files.list(folder)) {
            files = listed.filter(file -> file.getFileName().toString().startsWith("builds-"))
                    .sorted()
                    .toList();
        }
        List<Object> results = new ArrayList<>();
        for (Path file : files) {
            for (JsonNode build : mapper.readTree(Files.readString(file, StandardCharsets.UTF_8))) {
                results.add(replay(folder, build, texts));
            }
        }
        Files.writeString(Path.of(out), mapper.writeValueAsString(results), StandardCharsets.UTF_8);
        assertThat(results).as("no recorded report in " + rec).isNotEmpty();
    }

    private Map<String, Object> replay(Path folder, JsonNode build, SbpReportTexts texts) throws Exception {
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("scenario", build.get("scenario").asString());
        one.put("n", build.get("n").asInt());
        String booksFile = build.get("books").asString();
        String loadsFile = build.get("loads").asString();
        String key = booksFile + "|" + loadsFile;
        Snapshot snapshot = snapshots.get(key);
        if (snapshot == null) {
            snapshot = snapshot(folder, booksFile, loadsFile, key);
            snapshots.put(key, snapshot);
        }
        one.put("loads", loadNotes.get(key));
        Spec spec = SbpReportSpec.clean(spec(build.get("spec")));
        SbpReportBuilder builder = new SbpReportBuilder(snapshot, spec, texts);
        Result result = builder.build();
        one.put("result", resultOf(result));
        if (result.ok() && build.has("explains")) {
            List<Object> explains = new ArrayList<>();
            for (JsonNode asked : build.get("explains")) {
                explains.add(explain(builder, result, asked));
            }
            one.put("explains", explains);
        }
        List<Object> fields = new ArrayList<>();
        for (FieldView field :
                new SbpReportScreen(snapshot, spec, texts, builder).view(result).fields()) {
            if (!field.sub()) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("t", field.t());
                line.put("dim", field.dim());
                line.put("name", field.name());
                line.put("id", field.id());
                fields.add(line);
            }
        }
        one.put("fields", fields);
        List<Object> dims = new ArrayList<>();
        for (Book book : snapshot.books().all()) {
            List<String> options = snapshot.dims().levelDims().stream()
                    .filter(dk -> !SbpDimKeys.text(dk) && SbpDimKeys.parse(dk).bookId() == book.id())
                    .toList();
            if (!options.isEmpty()) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("book", book.id());
                line.put("options", options);
                line.put("def", options.getFirst());
                dims.add(line);
            }
        }
        one.put("dims", dims);
        return one;
    }

    private Map<String, Object> resultOf(Result result) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!result.ok()) {
            out.put("error", result.error());
            return out;
        }
        out.put("lines", result.lines());
        out.put("cols", result.cols());
        out.put("values", result.values());
        out.put("warnings", result.warnings());
        out.put("lentaRows", result.lentaRows());
        out.put("used", result.used());
        out.put("usedFileRows", result.usedFileRows());
        out.put("loadedFileRows", result.loadedFileRows());
        List<Object> sources = new ArrayList<>();
        for (Use use : result.sources()) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("id", use.source.id());
            line.put("used", use.used);
            line.put("skipped", use.skipped);
            line.put("grey", use.grey);
            line.put("usedRows", use.usedRows.size());
            line.put("unsetRows", use.unsetRows.size());
            line.put("lostRows", use.lostRows.size());
            Map<String, String> paths = new LinkedHashMap<>();
            use.paths.forEach((dim, path) -> paths.put(dim, path.key()));
            line.put("paths", paths);
            sources.add(line);
        }
        out.put("sources", sources);
        return out;
    }

    private Map<String, Object> explain(SbpReportBuilder builder, Result result, JsonNode asked) {
        Map<String, Object> out = new LinkedHashMap<>();
        String rowKey = asked.get("rk").asString();
        String colKey = asked.get("ck").asString();
        int vi = asked.get("vi").asInt();
        out.put("rk", rowKey);
        out.put("ck", colKey);
        out.put("vi", vi);
        List<ExplainPart> parts = builder.explain(result, rowKey, colKey, vi);
        if (parts == null) {
            out.put("missing", true);
            return out;
        }
        List<Object> lines = new ArrayList<>();
        for (ExplainPart part : parts) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("name", part.name());
            line.put("n", part.n());
            List<Object> rows = new ArrayList<>();
            for (ExplainRow row :
                    part.rows().subList(0, Math.min(EXPLAIN_ROWS, part.rows().size()))) {
                Map<String, Object> cell = new LinkedHashMap<>();
                cell.put("file", row.file());
                cell.put("sheet", row.sheet());
                cell.put("n", row.rowNo());
                cell.put("col", row.col());
                cell.put("value", row.text() != null ? row.text() : row.value());
                rows.add(cell);
            }
            line.put("rows", rows);
            lines.add(line);
        }
        out.put("parts", lines);
        return out;
    }

    private Snapshot snapshot(Path folder, String booksFile, String loadsFile, String key) throws Exception {
        SbpBooks books = booksByFile.get(booksFile);
        if (books == null) {
            books = books(mapper.readTree(Files.readString(folder.resolve(booksFile), StandardCharsets.UTF_8)));
            booksByFile.put(booksFile, books);
        }
        List<Source> sources = new ArrayList<>();
        Map<Long, List<Row>> rowsOf = new HashMap<>();
        Map<String, Object> notes = new LinkedHashMap<>();
        for (JsonNode recorded : mapper.readTree(Files.readString(folder.resolve(loadsFile), StandardCharsets.UTF_8))) {
            long id = recorded.get("id").asLong();
            JsonNode path = recorded.get("path");
            if (path == null || path.isNull()) {
                notes.put(String.valueOf(id), Map.of("error", "no path of the file in the record"));
                continue;
            }
            Read read = read(booksFile, books, recorded);
            Instant when = Instant.ofEpochMilli(recorded.get("when").asLong());
            JsonNode header = recorded.get("header");
            int cut = recorded.get("cut").asInt();
            List<Above> above = new ArrayList<>();
            for (JsonNode cell : recorded.get("above")) {
                above.add(
                        new Above(cell.get("cell").asString(), cell.get("text").asString()));
            }
            JsonNode psrc = recorded.get("psrc");
            Load load = new Load(
                    id,
                    SbpLoadRepository.STATUS_LOADED,
                    null,
                    recorded.get("file").asString(),
                    "",
                    0,
                    List.of(recorded.get("sheet").asString()),
                    recorded.get("sheet").asString(),
                    new Header(
                            header.get("top").asInt(),
                            header.get("bottom").asInt(),
                            header.get("left").asInt()),
                    when,
                    read.columns(),
                    cut == 0 ? null : cut,
                    psrc == null || psrc.isNull() ? null : psrc.asString(),
                    List.of(),
                    recorded.get("form").asLong(),
                    null,
                    null,
                    false,
                    above,
                    when,
                    0L);
            List<Key> keys = new ArrayList<>();
            List<String> unsupported = new ArrayList<>();
            for (Map.Entry<String, JsonNode> entry : recorded.get("constKeys").properties()) {
                if (entry.getKey().contains(":")) {
                    unsupported.add(entry.getKey());
                } else {
                    keys.add(new Key(
                            id, Long.parseLong(entry.getKey()), entry.getValue().asString(), null));
                }
            }
            for (JsonNode declined : recorded.get("declined")) {
                if (!declined.asString().contains(":")) {
                    keys.add(new Key(id, Long.parseLong(declined.asString()), null, null));
                }
            }
            sources.add(Source.of(load, keys, books));
            rowsOf.put(id, read.rows());
            Map<String, Object> note = new LinkedHashMap<>();
            note.put("roleKeys", unsupported);
            notes.put(String.valueOf(id), note);
        }
        Snapshot snapshot = Snapshot.of(key, key, books, sources, rowsOf, ZoneId.systemDefault());
        for (Source source : sources) {
            Info info = snapshot.lenta().byLoad.get(source.id());
            @SuppressWarnings("unchecked")
            Map<String, Object> note = (Map<String, Object>) notes.get(String.valueOf(source.id()));
            if (info != null && note != null) {
                note.put("loaded", info.rowCount);
                note.put("rejected", info.rejected);
                note.put("entries", info.rows);
            }
        }
        loadNotes.put(key, notes);
        return snapshot;
    }

    /** Reads the sheet of a recorded load with the columns as the record leaves them. */
    private Read read(String booksFile, SbpBooks books, JsonNode recorded) {
        JsonNode header = recorded.get("header");
        String key = booksFile + "|" + recorded.get("path").asString() + "|"
                + recorded.get("sheet").asString() + "|" + header + "|" + recorded.get("cols");
        Read known = reads.get(key);
        if (known != null) {
            return known;
        }
        Path file = Path.of(recorded.get("path").asString());
        Sheet sheet = Sheet.of(
                reader.full(file, recorded.get("sheet").asString()),
                new Header(
                        header.get("top").asInt(),
                        header.get("bottom").asInt(),
                        header.get("left").asInt()));
        Map<String, JsonNode> left = new HashMap<>();
        for (JsonNode col : recorded.get("cols")) {
            left.put(col.get("letter").asString(), col);
        }
        List<Column> columns = new ArrayList<>();
        for (Column guessed : SbpColumns.guess(sheet, books)) {
            columns.add(as(guessed, left.remove(guessed.letters())));
        }
        assertThat(left)
                .as("columns of the record the sheet has not: " + recorded.get("file"))
                .isEmpty();
        Read read = new Read(columns, SbpTotals.prepare(columns, sheet).data());
        reads.put(key, read);
        return read;
    }

    /** A column as the record leaves it; a column the record does not name is not loaded. */
    private static Column as(Column guessed, @Nullable JsonNode left) {
        if (left == null) {
            return new Column(
                    guessed.index(),
                    guessed.letters(),
                    guessed.fileName(),
                    guessed.name(),
                    guessed.examples(),
                    guessed.role(),
                    true,
                    guessed.formula(),
                    guessed.note(),
                    guessed.formulaSheets(),
                    guessed.by(),
                    guessed.req(),
                    guessed.reqSet(),
                    guessed.unit(),
                    "",
                    false,
                    false,
                    guessed.sibling(),
                    guessed.junk(),
                    guessed.kind());
        }
        String role = left.get("role").asString();
        boolean link = role.startsWith(SbpColumns.ROLE_REF);
        String fb = left.get("fb").asString();
        return new Column(
                guessed.index(),
                guessed.letters(),
                guessed.fileName(),
                left.get("name").asString(),
                guessed.examples(),
                role,
                false,
                guessed.formula(),
                guessed.note(),
                guessed.formulaSheets(),
                link ? left.get("by").asString() : null,
                link ? left.get("req").asBoolean() : null,
                true,
                left.get("unit").asInt(),
                fb,
                false,
                !fb.isEmpty(),
                guessed.sibling(),
                guessed.junk(),
                guessed.kind());
    }

    private static Spec spec(JsonNode recorded) {
        List<Field> rows = fields(recorded.get("rows"));
        List<Field> cols = fields(recorded.get("cols"));
        List<Value> values = new ArrayList<>();
        for (JsonNode value : recorded.get("values")) {
            String type = value.get("t").asString();
            values.add(new Value(
                    type,
                    text(value.get("name")),
                    text(value.get("agg")),
                    value.has("div") && !value.get("div").isNull()
                            ? value.get("div").asInt()
                            : null,
                    text(value.get("refId")),
                    value.has("a") ? value.get("a").asInt() : null,
                    value.has("b") ? value.get("b").asInt() : null,
                    value.has("pct") ? value.get("pct").asBoolean() : null));
        }
        List<Filter> filters = new ArrayList<>();
        for (JsonNode filter : recorded.get("filters")) {
            List<String> codes = new ArrayList<>();
            if (filter.has("codes")) {
                filter.get("codes").forEach(code -> codes.add(code.asString()));
            }
            filters.add(new Filter(
                    filter.get("t").asString(),
                    text(filter.get("refId")),
                    codes,
                    text(filter.get("from")),
                    text(filter.get("to"))));
        }
        Map<String, Level> levels = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : recorded.get("levels").properties()) {
            JsonNode level = entry.getValue();
            List<String> labels = null;
            if (level.has("labels")) {
                labels = new ArrayList<>();
                for (JsonNode label : level.get("labels")) {
                    labels.add(label.asString());
                }
            }
            Map<String, String> paths = null;
            if (level.has("paths")) {
                paths = new LinkedHashMap<>();
                for (Map.Entry<String, JsonNode> path : level.get("paths").properties()) {
                    paths.put(path.getKey(), path.getValue().asString());
                }
            }
            levels.put(
                    entry.getKey(),
                    new Level(
                            labels,
                            text(level.get("sort")),
                            level.has("byLabel") ? level.get("byLabel").asBoolean() : null,
                            paths));
        }
        return new Spec(
                rows,
                cols,
                values,
                filters,
                levels,
                recorded.get("periodKind").asString(),
                recorded.get("subRows").asBoolean(),
                recorded.get("subCols").asBoolean());
    }

    private static List<Field> fields(JsonNode recorded) {
        List<Field> fields = new ArrayList<>();
        for (JsonNode field : recorded) {
            fields.add(new Field(field.get("t").asString(), text(field.get("refId"))));
        }
        return fields;
    }

    private static @Nullable String text(@Nullable JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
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
            List<BookRole> roles = new ArrayList<>();
            for (JsonNode role : ref.get("roles")) {
                roles.add(new BookRole(role.get("id").asLong(), role.get("name").asString()));
            }
            books.add(new Book(
                    ref.get("id").asLong(),
                    ref.get("name").asString(),
                    ref.get("codeLen").asInt(),
                    ref.get("mainRole").asString(),
                    ref.get("rolesOn").asBoolean(),
                    cols,
                    rows,
                    roles));
        }
        return new SbpBooks(books);
    }
}
