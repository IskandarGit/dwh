package com.smartup24.cms.instance.sbp.loads;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.ColumnEdit;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.ColumnsView;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.Edit;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.MeasuresView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Full;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRoleRepository;
import com.smartup24.cms.instance.sbp.refs.SbpRefRowRepository;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

    static final Set<String> PLAIN_ROLES =
            Set.of(SbpColumns.ROLE_NUM, SbpColumns.ROLE_DATE, SbpColumns.ROLE_ID, SbpColumns.ROLE_TEXT);

    static final Set<Integer> UNITS = Set.of(1, 1000, 1_000_000);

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

    public ColumnsView get(long id) {
        Load load = files.requireDraft(id);
        return files.withFile(load, file -> {
            Sheet sheet = sheet(load, file);
            SbpBooks books = books();
            List<Column> stored = load.columns();
            List<Column> columns = known(load, sheet, books);
            return SbpColumnsViewBuilder.view(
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
                SbpColumnEdits.apply(change, cols, books, offered);
            }
            List<Column> columns =
                    SbpColumns.settle(cols.stream().map(Col::column).toList(), sheet, books);
            Integer cut = edit.cut() == null ? load.cut() : edit.cut();
            int cuts = SbpTotals.prepare(columns, sheet).cuts().size();
            if (edit.cut() != null && (edit.cut() < 1 || edit.cut() > Math.max(1, cuts))) {
                throw SbpLoadErrors.cutInvalid(Math.max(1, cuts));
            }
            inTransaction(userId, actor -> SbpLoadErrors.saved(loads.markup(id, columns, cut, revision, actor.name())));
            return SbpColumnsViewBuilder.view(
                    id, revision + 1, true, columns, cut, sheet, books, measuresView(columns, id));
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
            SbpColumnEdits.apply(
                    change.field() == null ? change : change.named(Objects.requireNonNull(role)), cols, books, offered);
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
        SbpColumnEdits.setMeasure(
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
     * the program guesses them; a file brought as a new period of a load, or in its place, takes the names a person
     * gave the columns of that load.
     */
    List<Column> known(Load load, Sheet sheet, SbpBooks books) {
        List<Column> stored = load.columns();
        if (stored != null) {
            return stored;
        }
        List<Column> guessed = SbpColumns.guess(sheet, books, forms.memo(sheet));
        Load origin = forms.origin(load);
        List<Column> earlier = origin == null ? null : origin.columns();
        return earlier == null ? guessed : SbpColumnNames.takenOver(guessed, earlier);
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
                    .map(col -> new BookCol(col.key(), col.name(), SbpColumnEdits.kind(col.type()), col.targetRefId()))
                    .toList();
            List<BookRow> rows = refRows.all(ref.id()).stream()
                    .map(row -> new BookRow(row.code(), row.name(), SbpColumnEdits.texts(row.vals())))
                    .toList();
            List<BookRole> roles = refRoles.list(ref.id()).stream()
                    .map(role -> new BookRole(role.id(), role.name()))
                    .toList();
            books.add(new Book(ref.id(), ref.name(), ref.codeLen(), ref.mainRole(), ref.rolesOn(), cols, rows, roles));
        }
        return new SbpBooks(books);
    }

    private void inTransaction(long userId, java.util.function.Consumer<AuditActor> write) {
        tx.executeWithoutResult(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            write.accept(actor);
        });
    }
}
