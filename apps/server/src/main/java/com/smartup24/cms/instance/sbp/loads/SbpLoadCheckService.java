package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.md.service.MdI18nService;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.LinkStat;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Missing;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Period;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Refused;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Reject;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Result;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService.Conflict;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Counts;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Finish;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Total;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The last step of loading a data file: the check of its rows and the loading itself. Before the rows are loaded
 * the check reads them from the file; after — from the rows kept, so it stays true to the reference books as they
 * are now.
 */
@Service
public class SbpLoadCheckService {

    /** How many rows that are not loaded the screen shows until a person asks for all. */
    public static final int REJECTED_SHOWN = 200;

    /** How many values that are not in a book the screen lists for a column. */
    public static final int MISSING_SHOWN = 30;

    /** A column none of whose values is in its book is most likely not a link, from this many rows on. */
    public static final int NONE_FOUND_MIN = 20;

    private static final int ROW_NUMBERS_SHOWN = 10;
    private static final String BLOCKED_ALL_CALC = "all_calc";
    private static final String BLOCKED_ALL_HIDDEN = "all_hidden";
    private static final String XLSX_TAIL = ".xlsx";
    private static final String APPLICATION = "smartupcms";
    private static final String APP_VERSION = "1.0";
    private static final int WHY_WIDTH = 80;

    private final SbpLoadRepository loads;
    private final SbpLoadRowRepository rows;
    private final SbpLoadService files;
    private final SbpLoadColumnsService columns;
    private final SbpLoadForms forms;
    private final MdI18nService i18n;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;

    public SbpLoadCheckService(
            SbpLoadRepository loads,
            SbpLoadRowRepository rows,
            SbpLoadService files,
            SbpLoadColumnsService columns,
            SbpLoadForms forms,
            MdI18nService i18n,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.loads = loads;
        this.rows = rows;
        this.files = files;
        this.columns = columns;
        this.forms = forms;
        this.i18n = i18n;
        this.actors = actors;
        this.tx = tx;
    }

    /** A cell of a row that is not loaded, by which the row is told apart; null — an empty cell. */
    public record KeyValue(String letters, @Nullable String value) {}

    /**
     * A row that is not loaded.
     *
     * @param why the code of the reason
     * @param col the letters of the column the reason is in
     * @param text the reason in words
     * @param keys the cells of the link columns, of their spare columns and of the column of the reason
     */
    public record RejectedRow(int rowNo, String why, String col, String text, List<KeyValue> keys) {}

    /**
     * A link column some of whose values are not in its book.
     *
     * @param by how its values are looked for: "code" or "name"
     * @param kindName a link by another kind of code: the name of the kind; null — by the own code of the book
     * @param missingCount how many different values are not in the book
     * @param missingRows in how many rows they stand
     * @param noneFound not one value is in the book, in many rows: the column is most likely not a link
     * @param missing the first of those values, the most frequent first
     */
    public record LinkView(
            String col,
            String name,
            String by,
            @Nullable String kindName,
            @Nullable Long bookId,
            @Nullable String bookName,
            int found,
            int byName,
            int empty,
            int missingCount,
            int missingRows,
            boolean noneFound,
            List<Missing> missing) {}

    /**
     * Rows that are not loaded for one reason in one column.
     *
     * @param fb the letters of the spare column of a link; empty — none
     * @param rowNos the numbers of the first of those rows
     */
    public record Problem(String why, String col, String name, String fb, int rows, List<Integer> rowNos) {}

    /** A column the file works out itself: not loaded. */
    public record CalcColumn(String letters, String name, @Nullable Formula formula) {}

    /**
     * @param status "draft" — the rows are not loaded yet; "loaded" — they are
     * @param blocked why there is nothing to load: "all_hidden" — every column is "not loaded", "all_calc" — the
     *     rest are worked out by the file itself; null — there is
     * @param read how many rows under the header hold anything
     * @param loaded how many of them are, or will be, loaded
     * @param rejectedCount how many are not, for a reason of their own
     * @param rejected those rows: the first ones, or all when asked
     * @param totals the rows of totals: not loaded
     * @param revision the revision of the load: a change of it names it
     * @param calc the columns the file works out itself: not loaded
     * @param cut the cut that is loaded, from 1; 0 — the sheet has no cuts
     * @param otherCutRows how many rows lie in the other cuts
     * @param conflicts columns that point at one book with no role: the rows cannot be loaded until told apart
     * @param columnNames the names of the columns that are loaded, by their letters
     */
    public record CheckView(
            long loadId,
            long revision,
            String status,
            String fileName,
            @Nullable String sheet,
            @Nullable String blocked,
            int read,
            int loaded,
            int rejectedCount,
            List<RejectedRow> rejected,
            List<LinkView> links,
            List<Problem> problems,
            List<Total> totals,
            List<CalcColumn> calc,
            List<Cut> cuts,
            int cut,
            int otherCutRows,
            @Nullable TotalCheck totalCheck,
            Period period,
            List<Conflict> conflicts,
            Map<String, String> columnNames)
            implements Revisioned {}

    /** A file to hand to the browser. */
    public record Download(String fileName, byte[] content) {}

    /** What a load is checked by: its columns, its rows, its cut and cuts. */
    private record Subject(
            Load load, List<Column> columns, List<Row> data, List<Cut> cuts, int cut, SbpBooks books, List<Above> above) {

        Result check() {
            return SbpCheck.check(columns, data, cut, load.periodSource(), books);
        }
    }

    /**
     * The check of the rows of a load.
     *
     * @param lang the language the reasons are worded in
     * @param all every row that is not loaded, not the first ones only
     */
    public CheckView check(long id, @Nullable String lang, boolean all) {
        Subject subject = subject(files.require(id), columns.books());
        return view(subject, subject.check(), texts(lang), all);
    }

    /** The counts of the rows of a loaded load against these books, as the list of loads shows them. */
    Counts counts(Load load, SbpBooks books) {
        Result result = subject(load, books).check();
        TotalCheck total = result.totalCheck();
        String state = "none";
        if (total != null) {
            state = total.cols().isEmpty() ? "empty" : total.bad() > 0 ? "bad" : "ok";
        }
        return new Counts(
                result.read(),
                result.loaded(),
                result.refused().size(),
                state,
                total == null ? 0 : total.cols().size(),
                total == null ? 0 : total.bad());
    }

    /**
     * Sets where the period of the rows comes from: "header", "load" or the letters of a date column. The change is
     * made from the revision the load was read at.
     */
    public CheckView setPeriod(long id, @Nullable String source, long revision, @Nullable String lang, long userId) {
        Subject subject = subject(files.require(id), columns.books());
        String wanted = source == null ? "" : source.strip();
        Period period = SbpCheck.period(SbpCheck.loaded(subject.columns()), null);
        if (period.options().stream().noneMatch(option -> option.source().equals(wanted))) {
            throw SbpLoadErrors.periodInvalid();
        }
        inTransaction(userId, actor -> SbpLoadErrors.saved(loads.period(id, wanted, revision, actor.name())));
        Subject changed = new Subject(
                files.require(id),
                subject.columns(),
                subject.data(),
                subject.cuts(),
                subject.cut(),
                subject.books(),
                subject.above());
        return view(changed, changed.check(), texts(lang), false);
    }

    /** How many times a file follows the load it is brought for, when that load keeps being replaced. */
    private static final int ORIGIN_TURNS = 50;

    /**
     * Loads the rows: keeps them by the columns that are loaded, with the columns, the cut and the period as they
     * are now, and lets the file go.
     */
    public CheckView load(long id, long revision, @Nullable String lang, long userId) {
        Load load = files.requireDraft(id);
        if (load.revision() != revision) {
            // The rows are loaded by the columns the person saw in the check: not by what another one left since.
            throw Revisions.conflict();
        }
        Subject subject = subject(load, columns.books());
        Result result = subject.check();
        if (result.columns().isEmpty()) {
            throw SbpLoadErrors.nothingToLoad();
        }
        List<Conflict> conflicts = SbpLoadColumnsService.conflicts(subject.columns(), subject.books());
        if (!conflicts.isEmpty()) {
            throw SbpLoadErrors.rolesConflict(String.join(", ", conflicts.getFirst().letters()));
        }
        Integer cut = subject.cut() == 0 ? null : subject.cut();
        Period period = result.period();
        inTransaction(userId, actor -> {
            // Two files brought for one load are loaded one after the other: the second waits here, not in a deadlock.
            // The load this file is brought for is locked and the file is read anew, until the two agree: while
            // the file waited, another one may have taken the place of that load (and a third one — of that one),
            // and then this file is brought for the newest of them.
            Load current = load;
            Long locked = null;
            for (int turn = 0; turn < ORIGIN_TURNS; turn++) {
                Long wanted = current.originId();
                if (wanted == null || wanted.equals(locked)) {
                    break;
                }
                loads.lock(wanted);
                locked = wanted;
                current = loads.find(id).orElse(current);
            }
            Load origin = forms.origin(current);
            // The source of the period a person chose in the wizard stays; else the one chosen for the load this
            // file is brought for, when the new columns still have it; else the one the program chooses.
            boolean chosen = load.periodSource() != null && !period.selected().equals(period.byDefault());
            String source = period.selected();
            String inherited = origin != null && origin.periodChosen() ? origin.periodSource() : null;
            if (!chosen
                    && inherited != null
                    && period.options().stream().anyMatch(option -> option.source().equals(inherited))) {
                source = inherited;
                chosen = true;
            }
            Finish finish = new Finish(
                    subject.columns(),
                    cut,
                    subject.cuts(),
                    source,
                    chosen,
                    origin == null ? null : origin.formNo(),
                    subject.above());
            if (loads.finish(id, finish, revision, actor.name()) == 0) {
                boolean draft = loads.find(id)
                        .map(now -> SbpLoadRepository.STATUS_DRAFT.equals(now.status()))
                        .orElse(false);
                throw draft ? Revisions.conflict() : SbpLoadErrors.alreadyLoaded();
            }
            rows.insert(id, subject.data());
            forms.loaded(load, subject.columns(), subject.above(), origin, subject.books(), actor.name());
        });
        files.dropFile(load, userId);
        return check(id, lang, false);
    }

    /** The rows that are not loaded as an Excel file: the number of the row, the reason, the loaded columns. */
    public Download rejected(long id, @Nullable String lang) {
        Subject subject = subject(files.require(id), columns.books());
        Result result = subject.check();
        if (result.refused().isEmpty()) {
            throw SbpLoadErrors.noRejected();
        }
        Texts texts = texts(lang);
        Map<String, Column> byLetters = byLetters(result.columns());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook workbook = new Workbook(out, APPLICATION, APP_VERSION);
            Worksheet sheet = workbook.newWorksheet(texts.of("sbp.check.xlsx.sheet"));
            sheet.value(0, 0, texts.of("sbp.check.xlsx.row"));
            sheet.value(0, 1, texts.of("sbp.check.xlsx.why"));
            sheet.width(1, WHY_WIDTH);
            for (int at = 0; at < result.columns().size(); at++) {
                Column column = result.columns().get(at);
                sheet.value(0, at + 2, column.letters() + " " + column.name());
            }
            sheet.range(0, 0, 0, result.columns().size() + 1).style().bold().set();
            int line = 1;
            for (Refused refused : result.refused()) {
                sheet.value(line, 0, refused.row().rowNo());
                sheet.value(line, 1, texts.reject(refused.why(), byLetters, subject.books()));
                @Nullable Cell[] cells = refused.row().cells;
                for (int at = 0; at < cells.length; at++) {
                    Cell cell = cells[at];
                    if (cell == null) {
                        continue;
                    }
                    if (SbpText.isNum(cell)) {
                        sheet.value(line, at + 2, SbpText.toNum(cell));
                    } else {
                        sheet.value(line, at + 2, cell.text());
                    }
                }
                line++;
            }
            workbook.finish();
        } catch (IOException failure) {
            throw new UncheckedIOException("The list of the rows that are not loaded cannot be written", failure);
        }
        String name = subject.load().fileName();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(XLSX_TAIL)) {
            name = name.substring(0, name.length() - XLSX_TAIL.length());
        }
        return new Download(texts.fill("sbp.check.xlsx.file", Map.of("file", name)) + XLSX_TAIL, out.toByteArray());
    }

    private Subject subject(Load load, SbpBooks books) {
        if (!load.draft()) {
            List<Column> stored = load.columns() == null ? List.of() : load.columns();
            List<Cut> cuts = load.cuts() == null ? List.of() : load.cuts();
            int cut = load.cut() == null ? 0 : load.cut();
            List<Above> above = load.above() == null ? List.of() : load.above();
            return new Subject(load, stored, rows.rows(load.id()), cuts, cut, books, above);
        }
        return files.withFile(load, file -> {
            Sheet sheet = columns.sheet(load, file);
            List<Column> known = columns.known(load, sheet, books);
            Prepared prepared = SbpTotals.prepare(known, sheet);
            int cuts = prepared.cuts().size();
            int chosen = load.cut() == null ? 1 : load.cut();
            int cut = cuts == 0 ? 0 : Math.min(Math.max(1, chosen), cuts);
            return new Subject(load, known, prepared.data(), prepared.cuts(), cut, books, sheet.above());
        });
    }

    private static CheckView view(Subject subject, Result result, Texts texts, boolean all) {
        Load load = subject.load();
        List<Column> loaded = result.columns();
        Map<String, Column> byLetters = byLetters(loaded);
        String blocked = null;
        if (loaded.isEmpty()) {
            boolean anyShown = subject.columns().stream().anyMatch(column -> !column.hidden());
            blocked = anyShown ? BLOCKED_ALL_CALC : BLOCKED_ALL_HIDDEN;
        }
        List<RejectedRow> rejected = new ArrayList<>();
        List<Refused> shown = all || result.refused().size() <= REJECTED_SHOWN
                ? result.refused()
                : result.refused().subList(0, REJECTED_SHOWN);
        for (Refused refused : shown) {
            Reject why = refused.why();
            rejected.add(new RejectedRow(
                    refused.row().rowNo(),
                    why.why(),
                    why.col(),
                    texts.reject(why, byLetters, subject.books()),
                    keys(loaded, refused)));
        }
        List<Total> totals = new ArrayList<>();
        for (Row row : result.totals()) {
            if (row.why != null) {
                totals.add(new Total(row.rowNo, row.why));
            }
        }
        Map<String, String> names = new LinkedHashMap<>();
        loaded.forEach(column -> names.put(column.letters(), column.name()));
        List<CalcColumn> calc = subject.columns().stream()
                .filter(column -> !column.hidden() && column.role().equals(SbpColumns.ROLE_CALC))
                .map(column -> new CalcColumn(column.letters(), column.name(), column.formula()))
                .toList();
        return new CheckView(
                load.id(),
                load.revision(),
                load.status(),
                load.fileName(),
                load.sheet(),
                blocked,
                result.read(),
                result.loaded(),
                result.refused().size(),
                rejected,
                links(result, byLetters, subject.books()),
                problems(result, byLetters),
                totals,
                calc,
                subject.cuts(),
                subject.cut(),
                result.otherCuts(),
                result.totalCheck(),
                result.period(),
                SbpLoadColumnsService.conflicts(subject.columns(), subject.books()),
                names);
    }

    private static Map<String, Column> byLetters(List<Column> columns) {
        Map<String, Column> byLetters = new LinkedHashMap<>();
        for (Column column : columns) {
            byLetters.put(column.letters(), column);
        }
        return byLetters;
    }

    /** The cells a row is told apart by: the link columns, their spare columns, the column of the reason. */
    private static List<KeyValue> keys(List<Column> loaded, Refused refused) {
        List<KeyValue> keys = new ArrayList<>();
        for (int at = 0; at < loaded.size(); at++) {
            Column column = loaded.get(at);
            String letters = column.letters();
            boolean spare = loaded.stream().anyMatch(other -> other.fb().equals(letters));
            if (column.link() || letters.equals(refused.why().col()) || spare) {
                Cell cell = refused.row().cells[at];
                keys.add(new KeyValue(letters, cell == null ? null : cell.text()));
            }
        }
        return keys;
    }

    private static List<LinkView> links(Result result, Map<String, Column> byLetters, SbpBooks books) {
        List<LinkView> links = new ArrayList<>();
        for (LinkStat stat : result.links()) {
            if (stat.missing().isEmpty()) {
                continue;
            }
            Column column = byLetters.get(stat.col());
            Book book = stat.bookId() == null ? null : books.book(stat.bookId());
            int missingRows = stat.missing().stream().mapToInt(Missing::rows).sum();
            List<Missing> first = stat.missing().size() <= MISSING_SHOWN
                    ? stat.missing()
                    : List.copyOf(stat.missing().subList(0, MISSING_SHOWN));
            links.add(new LinkView(
                    stat.col(),
                    column == null ? "" : column.name(),
                    column != null && SbpColumns.BY_NAME.equals(column.by()) ? SbpColumns.BY_NAME : SbpColumns.BY_CODE,
                    kindName(column, book),
                    stat.bookId(),
                    book == null ? null : book.name(),
                    stat.found(),
                    stat.byName(),
                    stat.empty(),
                    stat.missing().size(),
                    missingRows,
                    stat.found() == 0 && missingRows >= NONE_FOUND_MIN,
                    first));
        }
        return links;
    }

    /** The name of the kind of code the values of a link are written in; null — the own code of its book. */
    private static @Nullable String kindName(@Nullable Column column, @Nullable Book book) {
        String kind = column == null ? null : column.kind();
        if (kind == null || book == null || SbpColumns.BY_NAME.equals(column.by())) {
            return null;
        }
        return SbpBooks.kinds(book).stream()
                .filter(col -> col.key().equals(kind))
                .map(SbpBooks.BookCol::name)
                .findFirst()
                .orElse(null);
    }

    /** The rows that are not loaded for a reason other than a value not found, by the reason and the column. */
    private static List<Problem> problems(Result result, Map<String, Column> byLetters) {
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        for (String why : SbpCheck.WHYS) {
            if (why.equals(SbpCheck.WHY_NOT_FOUND)) {
                continue;
            }
            for (Refused refused : result.refused()) {
                if (refused.why().why().equals(why)) {
                    groups.computeIfAbsent(why + ":" + refused.why().col(), key -> new ArrayList<>())
                            .add(refused.row().rowNo());
                }
            }
        }
        List<Problem> problems = new ArrayList<>();
        groups.forEach((key, rowNos) -> {
            int split = key.indexOf(':');
            String letters = key.substring(split + 1);
            Column column = byLetters.get(letters);
            problems.add(new Problem(
                    key.substring(0, split),
                    letters,
                    column == null ? "" : column.name(),
                    column == null ? "" : column.fb(),
                    rowNos.size(),
                    List.copyOf(rowNos.subList(0, Math.min(rowNos.size(), ROW_NUMBERS_SHOWN)))));
        });
        return problems;
    }

    private Texts texts(@Nullable String lang) {
        Map<String, String> dictionary = i18n.effectiveDictionary(lang == null ? "" : lang);
        return new Texts(key -> dictionary.getOrDefault(key, key));
    }

    /** The reasons in words, in the language of the reader. */
    record Texts(Function<String, String> dictionary) {

        String of(String key) {
            return dictionary.apply(key);
        }

        String fill(String key, Map<String, Object> args) {
            String text = of(key);
            for (Map.Entry<String, Object> arg : args.entrySet()) {
                text = text.replace("{" + arg.getKey() + "}", String.valueOf(arg.getValue()));
            }
            return text;
        }

        private String column(@Nullable Column column, String letters) {
            return fill("sbp.check.col", Map.of("letters", letters, "name", column == null ? "" : column.name()));
        }

        String reject(Reject reject, Map<String, Column> byLetters, SbpBooks books) {
            Column column = byLetters.get(reject.col());
            String col = column(column, reject.col());
            String via = reject.via() == null ? null : column(byLetters.get(reject.via()), reject.via());
            String code = reject.code() == null ? "" : reject.code();
            return switch (reject.why()) {
                case SbpCheck.WHY_EMPTY_KEY ->
                    via == null
                            ? fill("sbp.check.reject.empty_key", Map.of("col", col))
                            : fill("sbp.check.reject.empty_key_spare", Map.of("col", col, "via", via));
                case SbpCheck.WHY_NOT_NUMBER -> fill("sbp.check.reject.not_number", Map.of("code", code, "col", col));
                case SbpCheck.WHY_NOT_DATE -> fill("sbp.check.reject.not_date", Map.of("code", code, "col", col));
                case SbpCheck.WHY_NO_PERIOD -> fill("sbp.check.reject.no_period", Map.of("col", col));
                default -> notFound(reject, column, col, via, code, books);
            };
        }

        private String notFound(
                Reject reject, @Nullable Column column, String col, @Nullable String via, String code, SbpBooks books) {
            Book book = reject.bookId() == null ? null : books.book(reject.bookId());
            boolean byName = column != null && SbpColumns.BY_NAME.equals(column.by());
            String where = via == null
                    ? col
                    : fill("sbp.check.reject.spare_of", Map.of("via", via, "letters", reject.col()));
            String text = fill(
                    byName ? "sbp.check.reject.not_found_name" : "sbp.check.reject.not_found_code",
                    Map.of("code", code, "book", book == null ? "?" : book.name(), "where", where));
            String note = null;
            if (reject.lostZero()) {
                note = of("sbp.check.reject.lost_zero");
            } else if (reject.tooLong() && book != null) {
                note = fill("sbp.check.reject.too_long", Map.of("len", code.length(), "max", book.codeLen()));
            }
            return note == null ? text : fill("sbp.check.reject.with_note", Map.of("text", text, "note", note));
        }
    }

    private void inTransaction(long userId, java.util.function.Consumer<AuditActor> write) {
        tx.executeWithoutResult(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            write.accept(actor);
        });
    }
}
