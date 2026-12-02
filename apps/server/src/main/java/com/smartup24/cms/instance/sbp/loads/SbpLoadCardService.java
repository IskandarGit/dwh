package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.core.pagination.KeysetPage;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.web.Revisioned;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Target;
import com.smartup24.cms.instance.sbp.loads.SbpFileKeys.Candidate;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService.MeasuresView;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Counts;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.StoredCounts;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.MeasureLine;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The list of loads with the counts of their rows, and the card of a loaded load: what it holds and what the whole
 * file belongs to. The counts are worked out from the rows kept and the reference books as they are now; they are
 * kept until the rows, the load or a book change, so the list does not read every row every time.
 */
@Service
public class SbpLoadCardService {

    /** How many rows of a book the choice of a key offers. */
    public static final int KEY_OPTIONS = 1000;

    private final SbpLoadRepository loads;
    private final SbpLoadExtrasRepository extras;
    private final SbpLoadService files;
    private final SbpLoadColumnsService columns;
    private final SbpLoadCheckService checks;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;
    private final TransactionTemplate apart;

    public SbpLoadCardService(
            SbpLoadRepository loads,
            SbpLoadExtrasRepository extras,
            SbpLoadService files,
            SbpLoadColumnsService columns,
            SbpLoadCheckService checks,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.loads = loads;
        this.extras = extras;
        this.files = files;
        this.columns = columns;
        this.checks = checks;
        this.actors = actors;
        this.tx = tx;
        // The counts are kept from a request that only reads: on a transaction of their own.
        this.apart = new TransactionTemplate(Objects.requireNonNull(tx.getTransactionManager()));
        this.apart.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * What the whole file belongs to in one book.
     *
     * @param name the full name of the row; empty — the book has no row with this code any more
     * @param auto where the program found the key; null — a person set it
     */
    public record KeyView(
            long bookId,
            String bookName,
            String code,
            String name,
            @Nullable List<String> auto) {}

    /** The load a file is brought for. */
    public record Origin(
            long id, String kind, String fileName, @Nullable String sheet) {}

    /**
     * A load in the list.
     *
     * @param counts the counts of its rows; null — the rows are not loaded yet
     * @param periodName the name of the date column the period comes from; null — it comes from elsewhere
     * @param formLoads how many loads its form has
     */
    public record Item(
            Load load,
            @Nullable Counts counts,
            List<KeyView> keys,
            @Nullable Origin origin,
            @Nullable String periodName,
            int formLoads) {}

    /** A loaded column on the card: the book and the role of a link in words. */
    public record ColumnLine(
            String letters,
            String name,
            String role,
            @Nullable String bookName,
            @Nullable String roleName) {}

    /** The rows of a book that fit the load, while it has no key in that book. */
    public record Hint(long bookId, String bookName, List<Candidate> candidates) {}

    public record BookRef(long id, String name) {}

    /** A row of a book to choose as a key. */
    public record KeyOption(String code, String name) {}

    /**
     * The rows of a book to choose a key from.
     *
     * @param more the book has more rows than are offered here
     */
    public record KeyOptions(List<KeyOption> rows, boolean more) {}

    /**
     * The card of a loaded load.
     *
     * @param revision the revision of the load: a change of a key names it
     * @param hints the books a row of which fits the load: one row — the program will set it itself once a report
     *     asks for the book; two and more — a person chooses
     * @param books the books a key may be set in
     * @param measures the measures of the load, in the order of its columns
     * @param measureOptions the measures a column may count in: the ones the other loaded files have and the
     *     ones the header of this load names
     */
    public record CardView(
            long loadId,
            long revision,
            String fileName,
            @Nullable String sheet,
            @Nullable Instant loadedAt,
            @Nullable String headerFirstCell,
            @Nullable Integer headerLastRow,
            List<ColumnLine> columns,
            List<KeyView> keys,
            List<Hint> hints,
            List<BookRef> books,
            @Nullable Origin origin,
            int formLoads,
            List<MeasureLine> measures,
            List<Known> measureOptions)
            implements Revisioned {}

    public KeysetPage<Item> page(@Nullable Integer limit, @Nullable String cursor) {
        KeysetPage<Load> page = files.page(limit, cursor);
        List<Long> ids = new ArrayList<>();
        List<Long> forms = new ArrayList<>();
        boolean anyLoaded = false;
        for (Load load : page.items()) {
            ids.add(load.id());
            if (!load.draft()) {
                anyLoaded = true;
                forms.add(Objects.requireNonNull(load.formNo()));
            }
        }
        SbpBooks books = anyLoaded ? columns.books() : new SbpBooks(List.of());
        String booksStamp = anyLoaded ? stamp(books) : "";
        Map<Long, StoredCounts> kept = extras.counts(ids);
        Map<Long, List<Key>> keys = extras.keys(ids);
        Map<Long, Integer> formSizes = loads.formSizes(forms);
        return page.map(load -> {
            if (load.draft()) {
                return new Item(load, null, List.of(), origin(load), null, 0);
            }
            return new Item(
                    load,
                    counts(load, books, booksStamp, kept.get(load.id())),
                    keyViews(keys.getOrDefault(load.id(), List.of()), books),
                    null,
                    periodName(load),
                    formSizes.getOrDefault(load.formNo(), 1));
        });
    }

    /** The load the file of this load is brought for; null — for none, or it is gone. */
    public @Nullable Origin origin(SbpLoadService.LoadView view) {
        return origin(view.load());
    }

    /** The load a draft is brought for; null — for none, or it is gone. */
    @Nullable
    Origin origin(Load load) {
        Long originId = load.originId();
        String kind = load.originKind();
        if (originId == null || kind == null) {
            return null;
        }
        return loads.find(originId)
                .map(origin -> new Origin(origin.id(), kind, origin.fileName(), origin.sheet()))
                .orElse(null);
    }

    public CardView card(long id) {
        Load load = requireLoaded(id);
        return card(load, columns.books());
    }

    /**
     * Sets what the whole file belongs to in a book: the row with this code. The change is made from the revision
     * the load was read at.
     */
    public CardView setKey(long id, long bookId, @Nullable String code, long revision, long userId) {
        Load load = requireLoaded(id);
        SbpBooks books = columns.books();
        Book book = books.book(bookId);
        if (book == null) {
            throw SbpLoadErrors.keyBookMissing();
        }
        String wanted = code == null ? "" : code;
        if (books.row(book, wanted) == null) {
            throw SbpLoadErrors.keyRowMissing(wanted);
        }
        inTransaction(userId, actor -> {
            SbpLoadErrors.saved(loads.claim(id, revision, actor));
            extras.putKey(id, bookId, wanted, null);
        });
        return card(requireLoaded(id), books);
    }

    /**
     * Takes the key of a book away; the program does not set it by itself again. The change is made from the
     * revision the load was read at, as setting a key is: a screen that counted before it does not put the key back
     * unknowingly.
     */
    public CardView clearKey(long id, long bookId, long revision, long userId) {
        requireLoaded(id);
        SbpBooks books = columns.books();
        if (books.book(bookId) == null) {
            throw SbpLoadErrors.keyBookMissing();
        }
        inTransaction(userId, actor -> {
            SbpLoadErrors.saved(loads.claim(id, revision, actor));
            extras.putKey(id, bookId, null, null);
        });
        return card(requireLoaded(id), books);
    }

    /**
     * Sets the measure the column with these letters counts in, and with it the columns of the load that count in
     * the same measure: one of the measures the files have, or (an empty text) the one the header names. The change
     * is made from the revision the load was read at.
     */
    public CardView setMeasure(
            long id, @Nullable String letters, @Nullable String measure, long revision, long userId) {
        requireLoaded(id);
        columns.changeMeasure(id, letters, measure, revision, userId);
        return card(requireLoaded(id), columns.books());
    }

    /** The first rows of a book to choose a key from. */
    public KeyOptions keyOptions(long id, long bookId) {
        requireLoaded(id);
        SbpBooks books = columns.books();
        Book book = books.book(bookId);
        if (book == null) {
            throw SbpLoadErrors.keyBookMissing();
        }
        List<KeyOption> options = new ArrayList<>();
        for (BookRow row : book.rows()) {
            if (options.size() == KEY_OPTIONS) {
                break;
            }
            options.add(new KeyOption(row.code(), SbpBooks.fullName(book, row)));
        }
        return new KeyOptions(options, book.rows().size() > options.size());
    }

    private CardView card(Load load, SbpBooks books) {
        List<Column> stored = load.columns() == null ? List.<Column>of() : load.columns();
        List<Above> above = load.above() == null ? List.<Above>of() : load.above();
        List<Key> keys = extras.keys(load.id());
        Map<Long, Key> byBook = new HashMap<>();
        keys.forEach(key -> byBook.put(key.bookId(), key));
        List<Candidate> candidates = SbpLoadForms.candidates(load, stored, above, books);
        List<Hint> hints = new ArrayList<>();
        List<BookRef> refs = new ArrayList<>();
        for (Book book : books.all()) {
            refs.add(new BookRef(book.id(), book.name()));
            Key key = byBook.get(book.id());
            if (key != null && !key.declined()) {
                continue;
            }
            List<Candidate> fit = SbpFileKeys.of(candidates, book.id());
            if (fit.isEmpty() || (fit.size() == 1 && key != null)) {
                continue;
            }
            hints.add(new Hint(book.id(), book.name(), fit));
        }
        List<ColumnLine> lines = new ArrayList<>();
        for (Column column : SbpCheck.loaded(stored)) {
            lines.add(line(column, books));
        }
        MeasuresView measures = columns.measuresView(stored, load.id());
        Header header = load.header();
        Long formNo = load.formNo();
        int formLoads = formNo == null ? 1 : loads.formSizes(List.of(formNo)).getOrDefault(formNo, 1);
        return new CardView(
                load.id(),
                load.revision(),
                load.fileName(),
                load.sheet(),
                load.loadedAt(),
                header == null ? null : SbpSheet.columnLetters(header.left()) + (header.top() + 1),
                header == null ? null : header.bottom() + 1,
                lines,
                keyViews(keys, books),
                hints,
                refs,
                origin(load),
                formLoads,
                measures.lines(),
                measures.options());
    }

    private static ColumnLine line(Column column, SbpBooks books) {
        Target target = Target.of(column.role());
        Book book = target == null ? null : books.book(target.bookId());
        if (target == null || book == null) {
            return new ColumnLine(column.letters(), column.name(), column.role(), null, null);
        }
        String roleName = book.mainRole();
        if (target.roleId() != 0) {
            roleName = "";
            for (Book member : books.family(book)) {
                for (BookRole role : member.roles()) {
                    if (role.id() == target.roleId()) {
                        roleName = role.name();
                    }
                }
            }
        }
        return new ColumnLine(
                column.letters(), column.name(), column.role(), book.name(), roleName.isEmpty() ? null : roleName);
    }

    private static List<KeyView> keyViews(List<Key> keys, SbpBooks books) {
        List<KeyView> views = new ArrayList<>();
        for (Key key : keys) {
            Book book = books.book(key.bookId());
            String code = key.code();
            if (book == null || code == null) {
                continue;
            }
            BookRow row = books.row(book, code);
            views.add(new KeyView(
                    book.id(), book.name(), code, row == null ? "" : SbpBooks.fullName(book, row), key.auto()));
        }
        return views;
    }

    private static @Nullable String periodName(Load load) {
        String source = load.periodSource();
        List<Column> stored = load.columns();
        if (source == null || stored == null) {
            return null;
        }
        for (Column column : stored) {
            if (column.letters().equals(source)) {
                return column.name();
            }
        }
        return null;
    }

    private Counts counts(Load load, SbpBooks books, String booksStamp, @Nullable StoredCounts kept) {
        String stamp = booksStamp + "|" + load.modifiedAt();
        if (kept != null && kept.stamp().equals(stamp)) {
            return kept.counts();
        }
        Counts counts = checks.counts(load, books);
        apart.executeWithoutResult(status -> extras.saveCounts(load.id(), stamp, counts));
        return counts;
    }

    /** A digest of everything in the books a check goes by: any change of a book gives another one. */
    static String stamp(SbpBooks books) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
        for (Book book : books.all()) {
            feed(digest, "book", Long.toString(book.id()), book.name(), Integer.toString(book.codeLen()));
            feed(digest, book.mainRole(), Boolean.toString(book.rolesOn()));
            book.cols()
                    .forEach(col -> feed(
                            digest, "col", col.key(), col.name(), col.kind().name(), String.valueOf(col.target())));
            book.roles().forEach(role -> feed(digest, "role", Long.toString(role.id()), role.name()));
            for (BookRow row : book.rows()) {
                feed(digest, "row", row.code(), row.name());
                new TreeMap<>(row.vals()).forEach((key, value) -> feed(digest, key, value));
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void feed(MessageDigest digest, String... parts) {
        for (String part : parts) {
            digest.update(part.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
        }
    }

    private Load requireLoaded(long id) {
        Load load = files.require(id);
        if (load.draft()) {
            throw SbpLoadErrors.notLoaded();
        }
        return load;
    }

    /** Runs a write under the name of the user: the write gets that name. */
    private void inTransaction(long userId, java.util.function.Consumer<String> write) {
        tx.executeWithoutResult(status -> {
            var actor = actors.user(userId);
            actors.apply(actor);
            write.accept(actor.name());
        });
    }
}
