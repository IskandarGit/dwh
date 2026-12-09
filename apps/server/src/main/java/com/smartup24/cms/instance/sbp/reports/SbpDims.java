package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.SbpMemo;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Dim;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Hop;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Resolved;
import com.smartup24.cms.instance.sbp.reports.SbpDimParts.RoleOf;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The fields of reports that are not numbers. A field is a reference book under a name a person gave: the name is
 * written at a column of a file that points at the book, or at a link that leads from the book of a column further
 * on, to another book. A file reaches a field only by what a person tied: its own column, a link marked for the
 * file, or "the whole file belongs to" set by hand — the program chooses no way by itself. One name may be given to
 * different ways in different files, and to several ways in one file: a row then takes the first way that is not
 * empty, in the order of the columns. A text column of a file that points at no book is a field too, as it is,
 * once a person marked it as one: a file brings many texts — names of people among them — that are no cuts.
 */
final class SbpDims {

    /**
     * The key of a field: the number of a book — the field is named as the book; "book:name" for a name a person
     * gave; "t:" and the name of a text column. "book:all" is a key of reports saved earlier: no field has it now.
     */
    static final Pattern DIM = Pattern.compile("[1-9]\\d{0,17}(:([1-9]\\d{0,17}|all))?|t:.{1,198}");

    /** The name of a key "book:all" of reports saved earlier. */
    static final long ANY_ROLE = -1;

    static final String ANY = "all";
    static final String TEXT = "t:";
    static final int TEXT_KEY_MAX = 198;

    /** The key of the path "the whole file belongs to". */
    static final String PATH_CONST = "const";

    static final char ARROW = '→';
    static final char QUOTE_OPEN = '«';
    static final char QUOTE_CLOSE = '»';

    final SbpBooks books;
    private final List<Source> sources;
    private final Map<Long, RoleOf> roles = new HashMap<>();
    private final Map<String, Book> textBooks = new LinkedHashMap<>();
    // The cuts of a report are read by several requests at once: what they work out on the way is kept in
    // concurrent maps through SbpMemo, and the list set later is volatile.
    private final ConcurrentMap<String, List<Path>> paths = new ConcurrentHashMap<>();
    private volatile @Nullable List<String> levelDims;

    private final SbpDimPaths finder;

    SbpDims(SbpBooks books, List<Source> sources) {
        this.books = books;
        this.sources = sources;
        for (Book book : books.all()) {
            for (BookRole role : book.roles()) {
                roles.put(role.id(), new RoleOf(book, role));
            }
        }
        long next = -2;
        for (Source source : sources) {
            for (Column column : source.columns()) {
                String dk = SbpDimKeys.textKey(column);
                if (dk != null && !textBooks.containsKey(dk)) {
                    // A text field has no book: it stands as a book without rows, so a value is signed by itself.
                    textBooks.put(dk, new Book(next--, column.name(), 1, "", false, List.of(), List.of(), List.of()));
                }
            }
        }
        this.finder = new SbpDimPaths(this);
    }

    /** The book of a field: a book without rows for a text field; null — the book or the field is gone. */
    @Nullable
    Book book(String dk) {
        if (SbpDimKeys.text(dk)) {
            return textBooks.get(dk);
        }
        Dim dim = SbpDimKeys.parse(dk);
        if (dim.roleId() == ANY_ROLE || (dim.roleId() > 0 && !roles.containsKey(dim.roleId()))) {
            return null;
        }
        return books.book(dim.bookId());
    }

    /** The name of a field as a person gave it: of a book — the name kept at it, else the name of the book. */
    String fieldName(String dk) {
        Book book = book(dk);
        if (book == null) {
            return "?";
        }
        return SbpDimKeys.text(dk)
                ? book.name()
                : fieldName(book, SbpDimKeys.parse(dk).roleId());
    }

    String fieldName(Book book, long roleId) {
        if (roleId == 0) {
            return SbpBooks.fieldName(book);
        }
        RoleOf role = roles.get(roleId);
        return role == null ? "?" : role.role().name();
    }

    /** The name of the book of a field; empty for a text field, "?" — the book is gone. */
    String bookName(String dk) {
        if (SbpDimKeys.text(dk)) {
            return "";
        }
        Book book = book(dk);
        return book == null ? "?" : book.name();
    }

    /** The ways from a load to a field, in the order a row tries them: by the columns of the file, the whole file last. */
    List<Path> pathsFor(Source source, String dk) {
        return SbpMemo.of(paths, source.id() + "|" + dk, () -> finder.findPaths(source, dk));
    }

    /** The steps of a way from a book by the keys of link columns; null — a column of the way is gone. */
    @Nullable
    List<Hop> hops(Book from, List<String> colKeys) {
        List<Hop> hops = new ArrayList<>();
        Book at = from;
        for (String colKey : colKeys) {
            BookCol col = SbpDimPaths.col(at, colKey);
            Long target = col == null ? null : col.target();
            Book next = col == null || col.kind() != Kind.REF || target == null ? null : books.book(target);
            if (next == null) {
                return null;
            }
            hops.add(new Hop(at.id(), colKey));
            at = next;
        }
        return hops;
    }

    /**
     * The way of a load to a field: its first way, with the ways a row takes after it when it gives nothing; null —
     * the load has no way.
     */
    @Nullable
    Path chosenPath(Source source, String dk) {
        List<Path> found = pathsFor(source, dk);
        Path chain = null;
        for (int at = found.size() - 1; at >= 0; at--) {
            chain = found.get(at).before(chain);
        }
        return chain;
    }

    /**
     * The fields reports offer: every name a file is tied under — the fields of one book next to each other, in the
     * order of the books, the field named as the book first — and after them the text columns of the files.
     */
    List<String> levelDims() {
        List<String> known = levelDims;
        if (known == null) {
            Map<Long, Set<Long>> byBook = new HashMap<>();
            Set<String> texts = new LinkedHashSet<>();
            for (Source source : sources) {
                source.constKeys().keySet().forEach(dk -> note(byBook, SbpDimKeys.parse(dk)));
                for (Column column : source.columns()) {
                    String text = SbpDimKeys.textKey(column);
                    if (text != null) {
                        texts.add(text);
                    }
                    Target target = Target.of(column.role());
                    if (target == null) {
                        continue;
                    }
                    note(byBook, new Dim(target.bookId(), target.roleId()));
                    column.linksOrNone().forEach(link -> note(byBook, new Dim(link.bookId(), link.roleId())));
                }
            }
            List<String> found = new ArrayList<>();
            for (Book book : books.all()) {
                for (long roleId : byBook.getOrDefault(book.id(), Set.of())) {
                    String dk = SbpDimKeys.key(book.id(), roleId);
                    if (sources.stream()
                            .anyMatch(source -> !pathsFor(source, dk).isEmpty())) {
                        found.add(dk);
                    }
                }
            }
            found.addAll(texts);
            known = List.copyOf(found);
            levelDims = known;
        }
        return known;
    }

    private static void note(Map<Long, Set<Long>> byBook, Dim dim) {
        // A sorted set keeps the field named as the book (0) first and the names in the order they were given.
        byBook.computeIfAbsent(dim.bookId(), id -> new TreeSet<>()).add(dim.roleId());
    }

    /**
     * What a row of a file comes to by a way, or by the first of the ways after it that gives anything. An empty
     * key column is looked for in the spare column of the load: its value is searched in the book of the key
     * column, by code or by name, and the links go on from there.
     */
    Resolved resolve(FileRow row, Info info, Path path, Book target) {
        for (Path at = path; at != null; at = at.next()) {
            Resolved one = finder.resolveOne(row, info, at, target);
            if (!one.empty()) {
                return one;
            }
        }
        return Resolved.EMPTY;
    }

    /**
     * The links that lead from a row of the book of one field to the row of another field, as the files are tied:
     * a file that reaches the first field by a column and its links reaches the second one by the same column and
     * the same links, and then some more. No file ties the two so — the links of the books themselves: one or two
     * link columns from the first book to the second. Null — the fields are not tied.
     */
    @Nullable
    List<Hop> way(String fromDk, String toDk) {
        if (fromDk.equals(toDk)) {
            return List.of();
        }
        if (SbpDimKeys.text(fromDk) || SbpDimKeys.text(toDk)) {
            return null;
        }
        for (Source source : sources) {
            for (Path from : pathsFor(source, fromDk)) {
                for (Path to : pathsFor(source, toDk)) {
                    String letter = from.letter();
                    boolean further = letter != null
                            && letter.equals(to.letter())
                            && to.hops().size() > from.hops().size()
                            && to.hops().subList(0, from.hops().size()).equals(from.hops());
                    if (further) {
                        return List.copyOf(
                                to.hops().subList(from.hops().size(), to.hops().size()));
                    }
                }
            }
        }
        Book from = book(fromDk);
        Book to = book(toDk);
        if (from == null || to == null || from.id() == to.id()) {
            return null;
        }
        return way(from, to.id());
    }

    /** One or two link columns that lead from a book to another; null — the books are not tied so near. */
    private @Nullable List<Hop> way(Book from, long toBookId) {
        for (BookCol link : from.cols()) {
            Long linked = link.target();
            if (link.kind() == Kind.REF && linked != null && linked == toBookId) {
                return List.of(new Hop(from.id(), link.key()));
            }
        }
        for (BookCol link : from.cols()) {
            Long linked = link.target();
            Book second = link.kind() != Kind.REF || linked == null ? null : books.book(linked);
            if (second == null || second.id() == from.id()) {
                continue;
            }
            for (BookCol far : second.cols()) {
                Long farTarget = far.target();
                if (far.kind() == Kind.REF && farTarget != null && farTarget == toBookId) {
                    return List.of(new Hop(from.id(), link.key()), new Hop(second.id(), far.key()));
                }
            }
        }
        return null;
    }

    /**
     * The code of the row a row of a book comes to by the links; null — a link is empty or names no row. An empty
     * link into the own book of the row is no end: the row has no row above it and stands for itself.
     */
    @Nullable
    String follow(String code, List<Hop> hops, Book target) {
        String at = code;
        for (Hop hop : hops) {
            Book book = books.book(hop.bookId());
            BookRow row = book == null ? null : SbpReportBridge.row(books, book, at);
            if (row == null) {
                return null;
            }
            String next = row.vals().get(hop.colKey());
            if (next == null || SbpReportBridge.trim(next).isEmpty()) {
                if (SbpDimPaths.toItself(book, hop.colKey())) {
                    continue;
                }
                return null;
            }
            at = next;
        }
        return SbpReportBridge.row(books, target, at) == null ? null : at;
    }

    /**
     * How a row of a book is signed: its code, its full name, the name of the row a link column points at, or its
     * code of another kind — several of them through a dot; the code itself when the book has no such row.
     */
    String labelOf(Book book, String code, List<String> labels) {
        BookRow row = SbpReportBridge.row(books, book, code);
        if (row == null) {
            return code;
        }
        List<String> parts = new ArrayList<>();
        for (String label : labels) {
            String part = part(book, row, label);
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        return parts.isEmpty() ? code : String.join(" · ", parts);
    }

    private String part(Book book, BookRow row, String label) {
        if (label.equals(SbpReportSpec.LABEL_CODE)) {
            return row.code();
        }
        if (label.equals(SbpReportSpec.LABEL_NAME)) {
            return SbpReportBridge.fullName(books, book, row);
        }
        for (BookCol col : book.cols()) {
            if (!col.key().equals(label)) {
                continue;
            }
            String value = row.vals().get(col.key());
            if (value == null || SbpReportBridge.trim(value).isEmpty()) {
                return "";
            }
            if (col.kind() == Kind.CODE) {
                return SbpReportBridge.trim(value);
            }
            Long target = col.target();
            Book linked = target == null ? null : books.book(target);
            BookRow linkedRow = linked == null ? null : SbpReportBridge.row(books, linked, value);
            return linked == null || linkedRow == null ? value : SbpReportBridge.fullName(books, linked, linkedRow);
        }
        return "";
    }

    /** The columns of a book a cut may be signed with: its links and its other kinds of code. */
    static List<BookCol> labelColumns(Book book) {
        return book.cols().stream()
                .filter(col -> col.kind() == Kind.REF || col.kind() == Kind.CODE)
                .toList();
    }
}
