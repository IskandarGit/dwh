package com.smartup24.cms.instance.sbp.loads;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Target;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Full;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.MeasureLine;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Total;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowRepository;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The step "what every column holds" of loading a data file. The program guesses by the header and the values of
 * the sheet and by the reference books; a person corrects the guess, and only then is it kept. Besides the columns
 * the step shows what will not be loaded because it repeats the rest: the rows of totals and the other cuts.
 */
@Service
public class SbpLoadColumnsService {

    private static final Set<String> PLAIN_ROLES =
            Set.of(SbpColumns.ROLE_NUM, SbpColumns.ROLE_DATE, SbpColumns.ROLE_ID, SbpColumns.ROLE_TEXT);

    private static final Set<Integer> UNITS = Set.of(1, 1000, 1_000_000);

    /**
     * The sheets read lately, by the file in the storage and the name of the sheet. The steps of the wizard — the
     * columns, the check, the loading — read the same sheet one after another; a stored file never changes, so
     * what was read once stays true. Few sheets are kept, for a short while, and the memory takes them back when
     * it runs short.
     */
    private final Cache<String, Full> sheets = Caffeine.newBuilder()
            .maximumSize(SHEETS_KEPT)
            .expireAfterAccess(Duration.ofMinutes(SHEETS_KEPT_MINUTES))
            .softValues()
            .build();

    private static final int SHEETS_KEPT = 3;
    private static final int SHEETS_KEPT_MINUTES = 10;
    private static final int PAGE = 500;

    private final SbpLoadRepository loads;
    private final SbpLoadService files;
    private final SbpLoadSheetReader reader;
    private final SbpRefRepository refs;
    private final SbpRefRowRepository refRows;
    private final SbpRefRoleRepository refRoles;
    private final SbpLoadForms forms;
    private final SbpFieldNames fieldNames;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;

    public SbpLoadColumnsService(
            SbpLoadRepository loads,
            SbpLoadService files,
            SbpLoadSheetReader reader,
            SbpRefRepository refs,
            SbpRefRowRepository refRows,
            SbpRefRoleRepository refRoles,
            SbpLoadForms forms,
            SbpFieldNames fieldNames,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.loads = loads;
        this.files = files;
        this.reader = reader;
        this.refs = refs;
        this.refRows = refRows;
        this.refRoles = refRoles;
        this.forms = forms;
        this.fieldNames = fieldNames;
        this.actors = actors;
        this.tx = tx;
    }

    /** A role of a book or of its family a link column may take. */
    public record RoleOption(long id, String name) {}

    /** A kind of code of a book the values of a link column may be written in: the key and the name of its column. */
    public record KindOption(String key, String name) {}

    /**
     * A book a column may point at.
     *
     * @param mainRole the name of the field of reports the book is when a person gives it no other
     * @param rolesOn always true: a column that points at a book is a field under a name
     * @param roles the names already given to fields of the book and of the books of its family
     * @param family the book and the books that are the same thing in another coding
     * @param kinds the other kinds of code of the book; none — the book has its own code only
     */
    public record BookOption(
            long id,
            String name,
            String mainRole,
            boolean rolesOn,
            List<RoleOption> roles,
            List<Long> family,
            List<KindOption> kinds) {}

    /**
     * Two columns that reports could not tell apart. There are none now: columns that point at one book under one
     * name are one field, and a row takes the first of them that is not empty.
     */
    public record Conflict(List<Long> books, List<String> letters) {}

    /**
     * @param changed a person changed the guess of the program
     * @param dataRows how many rows under the header hold anything in the loaded columns
     * @param totals the rows of totals: not loaded
     * @param cuts the cuts of the sheet; empty — the sheet is one piece
     * @param cut the cut that is loaded, from 1; 0 — the sheet has no cuts
     * @param revision the revision of the load: a change of the columns names it
     * @param empty for a link column, by its letters: how many of the rows that are loaded have an empty cell in it
     * @param measures the measures of the sheet: what its columns of numbers and of numbers of documents count in
     * @param measureOptions the measures a column may count in: the ones the loaded files have, the newest file
     *     first, and the ones the header of this sheet names
     */
    public record ColumnsView(
            long loadId,
            long revision,
            boolean changed,
            List<Column> columns,
            int dataRows,
            List<Total> totals,
            List<Cut> cuts,
            int cut,
            Map<String, Integer> empty,
            List<Conflict> conflicts,
            List<BookOption> books,
            List<MeasureLine> measures,
            List<Known> measureOptions)
            implements Revisioned {}

    /**
     * The measures of a sheet and the ones its columns may count in.
     *
     * @param lines the measures of the sheet, in the order of its columns
     * @param options the measures the other loaded files have, the newest file first, and after them the ones the
     *     header of the sheet names
     */
    public record MeasuresView(List<MeasureLine> lines, List<Known> options) {}

    /**
     * What a person changed in a column; a null field is left as it is.
     *
     * @param measure the measure the column counts in: one of the measures the files have; an empty text — the
     *     one its header names. The columns of the sheet that count in the same measure go with it
     * @param field a link: the name of the field of reports the column is; an empty text — as its book is named
     * @param inReports a text: whether the column is a field of reports
     */
    public record ColumnEdit(
            @Nullable String letters,
            @Nullable String name,
            @Nullable String role,
            @Nullable Boolean hidden,
            @Nullable String by,
            @Nullable Boolean req,
            @Nullable String fb,
            @Nullable Integer unit,
            @Nullable String kind,
            @Nullable String measure,
            @Nullable String field,
            @Nullable Boolean inReports) {

        /** The same change with the name of the field told as the role of the link. */
        ColumnEdit named(String role) {
            return new ColumnEdit(letters, name, role, hidden, by, req, fb, unit, kind, measure, null, inReports);
        }
    }

    public record Edit(@Nullable Integer cut, @Nullable List<ColumnEdit> columns) {}

    public ColumnsView get(long id) {
        Load load = files.requireDraft(id);
        return files.withFile(load, file -> {
            Sheet sheet = sheet(load, file);
            SbpBooks books = books();
            List<Column> stored = load.columns();
            List<Column> columns = known(load, sheet, books);
            return view(
                    load.id(),
                    load.revision(),
                    stored != null,
                    columns,
                    load.cut(),
                    sheet,
                    books,
                    measuresView(columns, id));
        });
    }

    /** Applies what a person changed and keeps the columns, from the revision the load was read at. */
    public ColumnsView change(long id, Edit edit, long revision, long userId) {
        Load load = files.requireDraft(id);
        return files.withFile(load, file -> {
            Sheet sheet = sheet(load, file);
            List<Column> before = known(load, sheet, books());
            List<ColumnEdit> asked = edit.columns() == null ? List.<ColumnEdit>of() : edit.columns();
            if (asked.stream().anyMatch(change -> change.field() != null)) {
                // The change is tried without the names first: a refused change leaves no name behind at a book.
                tried(asked, before, edit.cut(), sheet, id);
            }
            List<ColumnEdit> changes = named(asked, before, userId);
            // A name written just now is kept at its book: the books are read after it.
            SbpBooks books = books();
            List<Col> cols = SbpColumns.working(before);
            List<Known> offered = measuresView(before, id).options();
            for (ColumnEdit change : changes) {
                apply(change, cols, books, offered);
            }
            List<Column> columns =
                    SbpColumns.settle(cols.stream().map(Col::column).toList(), sheet, books);
            Integer cut = edit.cut() == null ? load.cut() : edit.cut();
            int cuts = SbpTotals.prepare(columns, sheet).cuts().size();
            if (edit.cut() != null && (edit.cut() < 1 || edit.cut() > Math.max(1, cuts))) {
                throw SbpLoadErrors.cutInvalid(Math.max(1, cuts));
            }
            inTransaction(userId, actor -> SbpLoadErrors.saved(loads.markup(id, columns, cut, revision, actor.name())));
            return view(id, revision + 1, true, columns, cut, sheet, books, measuresView(columns, id));
        });
    }

    /** Applies a change with every field named as its book, and keeps nothing: what is wrong with it is thrown. */
    private void tried(List<ColumnEdit> asked, List<Column> before, @Nullable Integer cut, Sheet sheet, long id) {
        SbpBooks books = books();
        List<Col> cols = SbpColumns.working(before);
        List<Known> offered = measuresView(before, id).options();
        for (ColumnEdit change : asked) {
            String role = change.role();
            if (change.field() != null && role == null) {
                String letters =
                        change.letters() == null ? "" : change.letters().strip();
                Target target = cols.stream()
                        .filter(col -> col.letters.equals(letters))
                        .findFirst()
                        .map(col -> Target.of(col.role))
                        .orElseThrow(() -> SbpLoadErrors.columnUnknown(letters));
                if (target == null) {
                    throw SbpLoadErrors.columnNotLink(letters);
                }
                role = SbpColumns.ROLE_REF + target.bookId();
            }
            apply(change.field() == null ? change : change.named(Objects.requireNonNull(role)), cols, books, offered);
        }
        List<Column> columns = SbpColumns.settle(cols.stream().map(Col::column).toList(), sheet, books);
        int cuts = SbpTotals.prepare(columns, sheet).cuts().size();
        if (cut != null && (cut < 1 || cut > Math.max(1, cuts))) {
            throw SbpLoadErrors.cutInvalid(Math.max(1, cuts));
        }
    }

    /**
     * The changes with every name of a field told as the role of its link: the name is found at the book of the
     * column, or kept there now. The book is the one the change turns the column to, else the one it points at.
     */
    private List<ColumnEdit> named(@Nullable List<ColumnEdit> changes, List<Column> before, long userId) {
        List<ColumnEdit> out = new ArrayList<>();
        for (ColumnEdit change : changes == null ? List.<ColumnEdit>of() : changes) {
            String field = change.field();
            if (field == null) {
                out.add(change);
                continue;
            }
            String letters = change.letters() == null ? "" : change.letters().strip();
            String role = change.role();
            if (role == null) {
                role = before.stream()
                        .filter(column -> column.letters().equals(letters))
                        .map(Column::role)
                        .findFirst()
                        .orElseThrow(() -> SbpLoadErrors.columnUnknown(letters));
            }
            Target target = Target.of(role);
            if (target == null) {
                throw SbpLoadErrors.columnNotLink(letters);
            }
            long bookId = target.bookId();
            long[] roleId = new long[1];
            inTransaction(userId, actor -> roleId[0] = fieldNames.id(bookId, field, letters, actor.name()));
            out.add(change.named(SbpColumns.ROLE_REF + bookId + (roleId[0] == 0 ? "" : ":" + roleId[0])));
        }
        return out;
    }

    /**
     * Sets the measure a column of a loaded load counts in: one of the measures the files have, or (an empty text)
     * the one its header names. The rows of the load stay as they are: reports read the measure of a column anew.
     * A file with the same header gets the same measure. The change is made from the revision the load was read at.
     */
    public void changeMeasure(long id, @Nullable String letters, @Nullable String measure, long revision, long userId) {
        Load load = files.require(id);
        if (load.draft()) {
            throw SbpLoadErrors.notLoaded();
        }
        List<Column> stored = load.columns() == null ? List.<Column>of() : load.columns();
        List<Col> cols = SbpColumns.working(stored);
        String wanted = letters == null ? "" : letters.strip();
        Col col = cols.stream()
                .filter(one -> one.letters.equals(wanted))
                .findFirst()
                .orElseThrow(() -> SbpLoadErrors.columnUnknown(wanted));
        setMeasure(
                col,
                measure == null ? "" : measure,
                cols,
                measuresView(stored, id).options());
        List<Column> columns = cols.stream().map(Col::column).toList();
        inTransaction(userId, actor -> {
            SbpLoadErrors.saved(loads.remark(id, columns, revision, actor.name()));
            forms.remember(columns, actor.name());
        });
    }

    /**
     * The measures of the columns of a load and the ones they may count in.
     *
     * @param loadId the load the columns are of: its own measures are not "of the other files"
     */
    public MeasuresView measuresView(List<Column> columns, long loadId) {
        List<List<Column>> others = new ArrayList<>();
        Long before = null;
        while (true) {
            List<Load> page = loads.page(before, PAGE);
            for (Load load : page) {
                List<Column> stored = load.columns();
                if (!load.draft() && stored != null && load.id() != loadId) {
                    others.add(stored);
                }
            }
            if (page.size() < PAGE) {
                break;
            }
            before = page.getLast().id();
        }
        List<Known> elsewhere = SbpMeasures.known(others);
        List<List<Column>> all = new ArrayList<>(others);
        all.add(columns.stream().map(Column::headerMeasured).toList());
        return new MeasuresView(SbpMeasures.lines(columns, elsewhere), SbpMeasures.known(all));
    }

    /** Forgets what a person changed: back to the guess of the program. */
    public ColumnsView reset(long id, long revision, long userId) {
        files.requireDraft(id);
        inTransaction(userId, actor -> SbpLoadErrors.saved(loads.markup(id, null, null, revision, actor.name())));
        return get(id);
    }

    /**
     * The columns of a load: as a person left them, else as they were left in a file with the same header, else as
     * the program guesses them.
     */
    List<Column> known(Load load, Sheet sheet, SbpBooks books) {
        List<Column> stored = load.columns();
        return stored == null ? SbpColumns.guess(sheet, books, forms.memo(sheet)) : stored;
    }

    Sheet sheet(Load load, java.nio.file.Path file) {
        String name = load.sheet();
        Header header = load.header();
        if (name == null || header == null) {
            throw SbpLoadErrors.headerRequired();
        }
        try {
            java.util.UUID fileId = load.fileId();
            Full full = fileId == null
                    ? reader.full(file, name)
                    : sheets.get(fileId + "|" + name, key -> reader.full(file, name));
            return Sheet.of(full, header);
        } catch (SbpLoadSheetReader.Unreadable unreadable) {
            RuntimeException error = SbpLoadErrors.unreadable();
            error.addSuppressed(unreadable);
            throw error;
        } catch (SbpLoadSheetReader.SheetMissing missing) {
            RuntimeException error = SbpLoadErrors.sheetMissing(name);
            error.addSuppressed(missing);
            throw error;
        }
    }

    /** Every live book with its shown columns, its rows and its roles. */
    public SbpBooks books() {
        List<Book> books = new ArrayList<>();
        for (Ref ref : refs.live()) {
            List<BookCol> cols = refs.columns(ref.id()).stream()
                    .filter(col -> !col.hidden())
                    .map(col -> new BookCol(col.key(), col.name(), kind(col.type()), col.targetRefId()))
                    .toList();
            List<BookRow> rows = refRows.all(ref.id()).stream()
                    .map(row -> new BookRow(row.code(), row.name(), texts(row.vals())))
                    .toList();
            List<BookRole> roles = refRoles.list(ref.id()).stream()
                    .map(role -> new BookRole(role.id(), role.name()))
                    .toList();
            books.add(new Book(ref.id(), ref.name(), ref.codeLen(), ref.mainRole(), ref.rolesOn(), cols, rows, roles));
        }
        return new SbpBooks(books);
    }

    private static Kind kind(ColType type) {
        if (type == ColType.TEXT) {
            return Kind.TEXT;
        }
        if (type == ColType.CODE) {
            return Kind.CODE;
        }
        return type == ColType.REF ? Kind.REF : Kind.OTHER;
    }

    private static Map<String, String> texts(Map<String, Object> vals) {
        Map<String, String> texts = new HashMap<>();
        vals.forEach((key, value) -> {
            if (value != null) {
                texts.put(key, String.valueOf(value));
            }
        });
        return texts;
    }

    private static void apply(ColumnEdit change, List<Col> cols, SbpBooks books, List<Known> offered) {
        String letters = change.letters() == null ? "" : change.letters().strip();
        Col col = cols.stream()
                .filter(one -> one.letters.equals(letters))
                .findFirst()
                .orElseThrow(() -> SbpLoadErrors.columnUnknown(letters));
        String name = change.name();
        if (name != null) {
            String clean = SbpSheet.clean(name);
            if (clean.length() > SbpPref.NAME_LEN_MAX) {
                throw SbpLoadErrors.columnNameTooLong(letters, SbpPref.NAME_LEN_MAX);
            }
            col.name = clean.isEmpty() ? col.fileName : clean;
        }
        if (change.hidden() != null) {
            col.hidden = change.hidden();
        }
        String role = change.role();
        if (role != null && !role.equals(col.role)) {
            setRole(col, role, books);
        }
        applyLink(change, col, cols, books);
        Integer unit = change.unit();
        if (unit != null) {
            if (!UNITS.contains(unit)) {
                throw SbpLoadErrors.columnSettingInvalid(letters);
            }
            col.unit = unit;
        }
        String measure = change.measure();
        if (measure != null) {
            setMeasure(col, measure, cols, offered);
        }
        Boolean inReports = change.inReports();
        if (inReports != null) {
            if (!col.role.equals(SbpColumns.ROLE_TEXT)) {
                throw SbpLoadErrors.columnSettingInvalid(letters);
            }
            col.inReports = inReports;
        }
    }

    /**
     * Sets the measure of a column: one of the offered ones of its kind, or (an empty text) the one its header
     * names. The loaded columns of the sheet that count in the same measure as this one go with it: the months of
     * one plan are one measure, and a person says so once.
     */
    static void setMeasure(Col col, String measure, List<Col> cols, List<Known> offered) {
        if (col.hidden || !SbpMeasures.measuredRole(col.role)) {
            throw SbpLoadErrors.columnSettingInvalid(col.letters);
        }
        boolean id = col.role.equals(SbpColumns.ROLE_ID);
        String wanted = SbpMeasures.key(SbpSheet.clean(measure));
        String chosen = wanted.isEmpty()
                ? null
                : offered.stream()
                        .filter(one ->
                                one.id() == id && SbpMeasures.key(one.name()).equals(wanted))
                        .map(Known::name)
                        .findFirst()
                        .orElseThrow(() -> SbpLoadErrors.columnSettingInvalid(col.letters));
        String now = SbpMeasures.key(SbpMeasures.name(col.measure, col.name, col.role));
        for (Col one : cols) {
            boolean together = !one.hidden
                    && one.role.equals(col.role)
                    && SbpMeasures.key(SbpMeasures.name(one.measure, one.name, one.role))
                            .equals(now);
            if (!together) {
                continue;
            }
            boolean asHeader = chosen == null
                    || SbpMeasures.key(SbpMeasures.headerName(one.name, one.role))
                            .equals(wanted);
            one.measure = asHeader ? null : chosen;
        }
    }

    /** A column that turns to another book loses the settings found for the old one. */
    private static void setRole(Col col, String role, SbpBooks books) {
        Target target = Target.of(role);
        boolean known = target == null
                ? PLAIN_ROLES.contains(role) || (role.equals(SbpColumns.ROLE_CALC) && col.formula != null)
                : roleOfFamily(target, books);
        if (!known) {
            throw SbpLoadErrors.columnRoleInvalid(col.letters);
        }
        Target old = Target.of(col.role);
        if (target == null || old == null || old.bookId() != target.bookId()) {
            col.links = null;
        }
        if (target != null && (old == null || old.bookId() != target.bookId())) {
            col.by = null;
            col.kind = null;
            col.req = null;
            col.reqSet = false;
            col.sibling = null;
            if (col.fbAuto) {
                col.fb = "";
                col.fbAuto = false;
            }
        }
        col.role = role;
        // A measure was chosen for a number or a number of a document: another kind of column does not keep it.
        col.measure = null;
        // The mark "a field of reports" is of a text: a column that became something else is marked anew.
        col.inReports = null;
    }

    private static boolean roleOfFamily(Target target, SbpBooks books) {
        Book book = books.book(target.bookId());
        if (book == null) {
            return false;
        }
        if (target.roleId() == 0) {
            return true;
        }
        for (Book member : books.family(book)) {
            for (BookRole role : member.roles()) {
                if (role.id() == target.roleId()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void applyLink(ColumnEdit change, Col col, List<Col> cols, SbpBooks books) {
        String by = change.by();
        Boolean req = change.req();
        String fb = change.fb();
        String kind = change.kind();
        if (by == null && req == null && fb == null && kind == null) {
            return;
        }
        if (!col.link()) {
            throw SbpLoadErrors.columnNotLink(col.letters);
        }
        if (by != null) {
            if (!by.equals(SbpColumns.BY_CODE) && !by.equals(SbpColumns.BY_NAME)) {
                throw SbpLoadErrors.columnSettingInvalid(col.letters);
            }
            col.by = by;
            if (by.equals(SbpColumns.BY_NAME)) {
                col.kind = null;
            }
        }
        if (kind != null) {
            // An empty kind is the own code of the book; any other must be a kind of code of the book of the column.
            if (!kind.isEmpty() && !SbpColumns.kindKnown(col.role, kind, books)) {
                throw SbpLoadErrors.columnSettingInvalid(col.letters);
            }
            col.kind = kind.isEmpty() ? null : kind;
            col.by = SbpColumns.BY_CODE;
        }
        if (req != null) {
            col.req = req;
            col.reqSet = true;
        }
        if (fb != null) {
            boolean other = fb.isEmpty() || cols.stream().anyMatch(one -> one != col && one.letters.equals(fb));
            if (!other) {
                throw SbpLoadErrors.columnSettingInvalid(col.letters);
            }
            col.fb = fb;
            col.fbAuto = false;
            col.fbSet = true;
        }
    }

    private static ColumnsView view(
            long loadId,
            long revision,
            boolean changed,
            List<Column> columns,
            @Nullable Integer chosen,
            Sheet sheet,
            SbpBooks books,
            MeasuresView measures) {
        Prepared prepared = SbpTotals.prepare(columns, sheet);
        int cuts = prepared.cuts().size();
        int cut = cuts == 0 ? 0 : Math.min(Math.max(1, chosen == null ? 1 : chosen), cuts);
        Map<String, Integer> empty = new LinkedHashMap<>();
        for (Column column : columns) {
            if (column.hidden() || !column.link()) {
                continue;
            }
            int count = 0;
            for (SbpTotals.Row row : prepared.data()) {
                if (!row.total()
                        && (cut == 0 || row.cut() == cut)
                        && sheet.at(row.rowNo() - 1, column.index()) == null) {
                    count++;
                }
            }
            empty.put(column.letters(), count);
        }
        return new ColumnsView(
                loadId,
                revision,
                changed,
                columns,
                prepared.rows(),
                prepared.totals(),
                prepared.cuts(),
                cut,
                empty,
                conflicts(columns, books),
                options(books),
                measures.lines(),
                measures.options());
    }

    /** None: columns that point at one book under one name are one field of reports. */
    static List<Conflict> conflicts(List<Column> columns, SbpBooks books) {
        return List.of();
    }

    private static List<BookOption> options(SbpBooks books) {
        List<BookOption> options = new ArrayList<>();
        for (Book book : books.all()) {
            List<Book> family = books.family(book);
            List<RoleOption> roles = new ArrayList<>();
            for (Book member : family) {
                for (BookRole role : member.roles()) {
                    roles.add(new RoleOption(role.id(), role.name()));
                }
            }
            options.add(new BookOption(
                    book.id(),
                    book.name(),
                    SbpBooks.fieldName(book),
                    true,
                    roles,
                    family.stream().map(Book::id).toList(),
                    SbpBooks.kinds(book).stream()
                            .map(col -> new KindOption(col.key(), col.name()))
                            .toList()));
        }
        return options;
    }

    private void inTransaction(long userId, java.util.function.Consumer<AuditActor> write) {
        tx.executeWithoutResult(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            write.accept(actor);
        });
    }
}
