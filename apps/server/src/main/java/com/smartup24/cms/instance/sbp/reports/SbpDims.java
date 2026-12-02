package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.SbpMemo;
import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.By;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Target;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Info;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Key;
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

    private static final String ANY = "all";
    private static final String TEXT = "t:";
    private static final int TEXT_KEY_MAX = 198;

    /** The key of the path "the whole file belongs to". */
    static final String PATH_CONST = "const";

    private static final char ARROW = '→';
    private static final char QUOTE_OPEN = '«';
    private static final char QUOTE_CLOSE = '»';

    /** The book and the name of a field; {@code roleId} 0 — the field is named as the book. */
    record Dim(long bookId, long roleId) {}

    /** A step from a row of a book to the row its link column points at. */
    record Hop(long bookId, String colKey) {}

    /**
     * A way from a load to a field.
     *
     * @param key tells the ways of one load to one field apart: the letters of the column and the links after it
     * @param letter the letters of the column the way starts at; null — the whole file belongs to one row
     * @param constCode the code of that row; null — the way starts at a column
     * @param label the column and the links in words; empty for "the whole file"
     * @param text the way is a text column: its cell is the value itself
     * @param next the way a row takes when this one gives nothing; null — none
     */
    record Path(
            String key,
            @Nullable String letter,
            List<Hop> hops,
            @Nullable String constCode,
            String label,
            boolean text,
            @Nullable Path next) {

        boolean whole() {
            return constCode != null;
        }

        Path before(@Nullable Path after) {
            return new Path(key, letter, hops, constCode, label, text, after);
        }
    }

    /** What a row of a file comes to by a path: a row of the book, a code the book has not, or nothing. */
    record Resolved(@Nullable String code, @Nullable String missing, boolean empty) {

        static final Resolved EMPTY = new Resolved(null, null, true);

        static Resolved found(String code) {
            return new Resolved(code, null, false);
        }

        static Resolved lost(String code) {
            return new Resolved(null, code, false);
        }
    }

    /** A name a person gave to a field of a book, with the book. */
    record RoleOf(Book book, BookRole role) {}

    private final SbpBooks books;
    private final List<Source> sources;
    private final Map<Long, RoleOf> roles = new HashMap<>();
    private final Map<String, Book> textBooks = new LinkedHashMap<>();
    // The cuts of a report are read by several requests at once: what they work out on the way is kept in
    // concurrent maps through SbpMemo, and the list set later is volatile.
    private final ConcurrentMap<String, List<Path>> paths = new ConcurrentHashMap<>();
    private volatile @Nullable List<String> levelDims;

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
                String dk = textKey(column);
                if (dk != null && !textBooks.containsKey(dk)) {
                    // A text field has no book: it stands as a book without rows, so a value is signed by itself.
                    textBooks.put(dk, new Book(next--, column.name(), 1, "", false, List.of(), List.of(), List.of()));
                }
            }
        }
    }

    static String key(long bookId, long roleId) {
        if (roleId == ANY_ROLE) {
            return bookId + ":" + ANY;
        }
        return roleId == 0 ? String.valueOf(bookId) : bookId + ":" + roleId;
    }

    /**
     * The key of the field a text column is: by its name in reports, whatever the case; null — not a text column a
     * person marked as a field.
     */
    static @Nullable String textKey(Column column) {
        if (!column.reported()) {
            return null;
        }
        String name = SbpReportBridge.normName(column.name());
        if (name.isEmpty()) {
            return null;
        }
        return TEXT + (name.length() > TEXT_KEY_MAX ? name.substring(0, TEXT_KEY_MAX) : name);
    }

    /** The field is a text column of the files. */
    static boolean text(String dk) {
        return dk.startsWith(TEXT);
    }

    /** The book and the name of a field of a book; a text field has neither. */
    static Dim parse(String dk) {
        if (text(dk)) {
            return new Dim(0, 0);
        }
        int split = dk.indexOf(':');
        if (split < 0) {
            return new Dim(Long.parseLong(dk), 0);
        }
        String role = dk.substring(split + 1);
        return new Dim(Long.parseLong(dk.substring(0, split)), role.equals(ANY) ? ANY_ROLE : Long.parseLong(role));
    }

    /** The book of a field: a book without rows for a text field; null — the book or the field is gone. */
    @Nullable
    Book book(String dk) {
        if (text(dk)) {
            return textBooks.get(dk);
        }
        Dim dim = parse(dk);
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
        return text(dk) ? book.name() : fieldName(book, parse(dk).roleId());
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
        if (text(dk)) {
            return "";
        }
        Book book = book(dk);
        return book == null ? "?" : book.name();
    }

    /** The ways from a load to a field, in the order a row tries them: by the columns of the file, the whole file last. */
    List<Path> pathsFor(Source source, String dk) {
        return SbpMemo.of(paths, source.id() + "|" + dk, () -> findPaths(source, dk));
    }

    private List<Path> findPaths(Source source, String dk) {
        List<Path> out = new ArrayList<>();
        if (text(dk)) {
            for (Column column : source.columns()) {
                if (dk.equals(textKey(column))) {
                    out.add(new Path(column.letters(), column.letters(), List.of(), null, head(column), true, null));
                }
            }
            return List.copyOf(out);
        }
        Dim dim = parse(dk);
        if (book(dk) == null) {
            return List.of();
        }
        for (Column column : source.columns()) {
            Target target = Target.of(column.role());
            Book first = target == null ? null : books.book(target.bookId());
            if (target == null || first == null) {
                continue;
            }
            if (first.id() == dim.bookId() && target.roleId() == dim.roleId()) {
                out.add(new Path(column.letters(), column.letters(), List.of(), null, head(column), false, null));
            }
            for (Link link : column.linksOrNone()) {
                if (link.bookId() != dim.bookId() || link.roleId() != dim.roleId()) {
                    continue;
                }
                List<Hop> hops = hops(first, link.hops());
                if (hops != null && !hops.isEmpty() && end(hops) == dim.bookId()) {
                    out.add(new Path(
                            column.letters() + ">" + String.join(">", link.hops()),
                            column.letters(),
                            hops,
                            null,
                            head(column) + linkWords(hops),
                            false,
                            null));
                }
            }
        }
        String whole = dim.roleId() == 0 ? source.constKeys().get(dk) : null;
        if (whole != null) {
            out.add(new Path(PATH_CONST, null, List.of(), whole, "", false, null));
        }
        return List.copyOf(out);
    }

    private static String head(Column column) {
        return column.letters() + " " + QUOTE_OPEN + column.name() + QUOTE_CLOSE;
    }

    /** The links of a way in words: every book on the way, then the link column the way ends with. */
    private String linkWords(List<Hop> hops) {
        StringBuilder words = new StringBuilder();
        String last = "";
        for (Hop hop : hops) {
            Book book = books.book(hop.bookId());
            words.append(' ')
                    .append(ARROW)
                    .append(' ')
                    .append(QUOTE_OPEN)
                    .append(book == null ? "?" : book.name())
                    .append(QUOTE_CLOSE);
            BookCol col = book == null ? null : col(book, hop.colKey());
            last = col == null ? "?" : col.name();
        }
        return words.append(' ').append(ARROW).append(' ').append(last).toString();
    }

    /** The steps of a way from a book by the keys of link columns; null — a column of the way is gone. */
    @Nullable
    List<Hop> hops(Book from, List<String> colKeys) {
        List<Hop> hops = new ArrayList<>();
        Book at = from;
        for (String colKey : colKeys) {
            BookCol col = col(at, colKey);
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

    /** The book a way of at least one step ends at. */
    private long end(List<Hop> hops) {
        Hop last = hops.getLast();
        Book book = books.book(last.bookId());
        BookCol col = book == null ? null : col(book, last.colKey());
        Long target = col == null ? null : col.target();
        return target == null ? 0 : target;
    }

    private static @Nullable BookCol col(Book book, String colKey) {
        for (BookCol col : book.cols()) {
            if (col.key().equals(colKey)) {
                return col;
            }
        }
        return null;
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
                source.constKeys().keySet().forEach(dk -> note(byBook, parse(dk)));
                for (Column column : source.columns()) {
                    String text = textKey(column);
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
                    String dk = key(book.id(), roleId);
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
            Resolved one = resolveOne(row, info, at, target);
            if (!one.empty()) {
                return one;
            }
        }
        return Resolved.EMPTY;
    }

    private Resolved resolveOne(FileRow row, Info info, Path path, Book target) {
        String code;
        String whole = path.constCode();
        if (whole != null) {
            code = whole;
        } else if (path.text()) {
            Integer at = info.columnAt.get(path.letter());
            String value = at == null ? null : row.raw[at];
            String shown = value == null ? "" : SbpReportBridge.trim(value);
            return shown.isEmpty() ? Resolved.EMPTY : Resolved.found(shown);
        } else {
            Integer at = info.keyAt.get(path.letter());
            Key key = at == null ? null : row.keys[at];
            if (key == null || key.empty) {
                String spare = info.fallbacks.get(path.letter());
                Integer spareAt = spare == null ? null : info.columnAt.get(spare);
                String value = spareAt == null ? null : row.raw[spareAt];
                if (value == null) {
                    return Resolved.EMPTY;
                }
                Book from = key != null && key.refId != null ? books.book(key.refId) : null;
                Book searched = from == null ? target : from;
                Hit hit = SbpReportBridge.lookup(books, searched, value, By.ANY);
                if (hit == null) {
                    return Resolved.lost(value);
                }
                code = hit.code();
            } else {
                String kept = key.code == null ? "" : key.code;
                if (!key.found) {
                    return Resolved.lost(kept);
                }
                code = kept;
            }
        }
        for (Hop hop : path.hops()) {
            Book book = books.book(hop.bookId());
            BookRow bookRow = book == null ? null : SbpReportBridge.row(books, book, code);
            if (bookRow == null) {
                return Resolved.lost(code);
            }
            String next = bookRow.vals().get(hop.colKey());
            if (next == null || SbpReportBridge.trim(next).isEmpty()) {
                return Resolved.EMPTY;
            }
            code = next;
        }
        return SbpReportBridge.row(books, target, code) == null ? Resolved.lost(code) : Resolved.found(code);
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
        if (text(fromDk) || text(toDk)) {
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

    /** The code of the row a row of a book comes to by the links; null — a link is empty or names no row. */
    @Nullable
    String follow(String code, List<Hop> hops, Book target) {
        String at = code;
        for (Hop hop : hops) {
            Book book = books.book(hop.bookId());
            BookRow row = book == null ? null : SbpReportBridge.row(books, book, at);
            String next = row == null ? null : row.vals().get(hop.colKey());
            if (next == null || SbpReportBridge.trim(next).isEmpty()) {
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
            return SbpReportBridge.fullName(book, row);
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
            return linked == null || linkedRow == null ? value : SbpReportBridge.fullName(linked, linkedRow);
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
