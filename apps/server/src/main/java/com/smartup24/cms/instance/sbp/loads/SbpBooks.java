package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.SbpMemo;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Keys;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The reference books as the guesses of a load see them: every live book with its columns, rows and roles, held in
 * memory while one sheet is looked at. A value of a file is looked for in a book by code, by another code of the
 * row, or by name — exact first, loose next. A book may list its rows under several kinds of code: besides the own
 * code of a row, a column of the book marked as a kind of code holds the code the row goes by elsewhere.
 */
public final class SbpBooks {

    static final Pattern SUFFIX = SbpText.pattern("book.suffix", true);
    static final Pattern JOIN = SbpText.pattern("book.join", true);
    static final Pattern PURPOSE = SbpText.pattern("book.purpose", true);
    static final Pattern TYPE = SbpText.pattern("book.type", true);
    static final Pattern NOTE = SbpText.pattern("book.note", true);
    static final String JOIN_TIGHT = SbpText.word("join.tight");
    static final String JOIN_HYPHEN = SbpText.word("join.hyphen");
    static final Pattern ALT_SPLIT = Pattern.compile("[;,\\s\\u00a0]+");
    private static final Pattern ZERO_LED = Pattern.compile("0+\\d+");
    private static final Pattern LEADING_ZEROS = Pattern.compile("^0+");
    static final Pattern DIGITS = Pattern.compile("\\d+");
    static final Pattern PARENTHESES = Pattern.compile("\\([^)]*\\)");
    static final Set<String> GENERIC = SbpText.wordSet("generic");
    static final Set<String> FAMILY_GENERIC = SbpText.wordSet("family.generic");

    private final List<Book> books;
    private final Map<Long, Book> byId = new HashMap<>();
    // The books of a report are read by several requests at once: what they work out on the way is kept in
    // concurrent maps through SbpMemo, and the list set later is volatile.
    private final ConcurrentMap<Long, Index> indexes = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, Map<String, BookRow>> rowsByCode = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, List<Book>> siblings = new ConcurrentHashMap<>();
    private volatile @Nullable List<Keys> keys;

    public SbpBooks(List<Book> books) {
        this.books = List.copyOf(books);
        for (Book book : books) {
            byId.put(book.id(), book);
        }
    }

    public List<Book> all() {
        return books;
    }

    /**
     * The name of the field of reports a book is when a person gave it no other: the name kept at the book as its
     * own (books set up earlier have one), else the name of the book.
     */
    public static String fieldName(Book book) {
        String own = SbpText.trim(book.mainRole());
        return own.isEmpty() ? book.name() : own;
    }

    public @Nullable Book book(long id) {
        return byId.get(id);
    }

    @Nullable
    BookRow row(Book book, String code) {
        return SbpMemo.of(rowsByCode, book.id(), () -> {
                    Map<String, BookRow> rows = new HashMap<>();
                    for (BookRow row : book.rows()) {
                        rows.putIfAbsent(row.code(), row);
                    }
                    return rows;
                })
                .get(code);
    }

    /**
     * The name of a row as reports and lists show it. A row with a name of its own goes by it. A row without one
     * goes by the row its first filled link points at — by the name of that row, found the same way down the chain
     * of links — and its own suffix, purpose, type and note follow as they follow an own name ("Region": a code, the
     * suffix and a link to the book of place names — one name "Andijan region"). A row met again on the way gives
     * nothing: links in a circle end there.
     */
    public String label(Book book, BookRow row) {
        return label(book, row, new HashSet<>());
    }

    /** The same for the row with this code; an empty text — the book has no such row. */
    public String label(Book book, String code) {
        BookRow row = row(book, code);
        return row == null ? "" : label(book, row);
    }

    private String label(Book book, BookRow row, Set<String> met) {
        String own = SbpText.trim(row.name());
        if (own.isEmpty()) {
            if (!met.add(book.id() + ":" + row.code())) {
                return "";
            }
            own = byLink(book, row, met);
        }
        return SbpBookNames.fullName(book, row, own);
    }

    /** The name of the row the first filled link of a row points at; a link that leads to no name is passed by. */
    private String byLink(Book book, BookRow row, Set<String> met) {
        for (BookCol col : book.cols()) {
            Long target = col.target();
            String code = SbpText.trim(row.vals().getOrDefault(col.key(), ""));
            Book linked = col.kind() != Kind.REF || target == null || code.isEmpty() ? null : byId.get(target);
            BookRow linkedRow = linked == null ? null : row(linked, code);
            String name = linked == null || linkedRow == null ? "" : label(linked, linkedRow, met);
            if (!name.isEmpty()) {
                return name;
            }
        }
        return "";
    }

    /** The value of a column of the row with this code; null — the book has no such row. */
    @Nullable
    String value(Book book, String code, String colKey) {
        BookRow row = row(book, code);
        return row == null ? null : SbpText.trim(row.vals().getOrDefault(colKey, ""));
    }

    List<Keys> keys() {
        List<Keys> known = keys;
        if (known == null) {
            known = books.stream().map(SbpBookNames::keysOf).toList();
            keys = known;
        }
        return known;
    }

    /**
     * The books that are the same thing in another coding: every word of the name of one is among the words of the
     * name of the other ("District" and "District (4 digits)").
     */
    public List<Book> siblings(Book book) {
        return SbpMemo.of(siblings, book.id(), () -> {
            List<String> mine = SbpBookNames.familyWords(book.name());
            if (mine.isEmpty()) {
                return List.of();
            }
            List<Book> found = new ArrayList<>();
            for (Book other : books) {
                if (other.id() == book.id()) {
                    continue;
                }
                List<String> theirs = SbpBookNames.familyWords(other.name());
                if (SbpBookNames.subset(mine, theirs) || SbpBookNames.subset(theirs, mine)) {
                    found.add(other);
                }
            }
            return found;
        });
    }

    /** The book and its siblings. */
    public List<Book> family(Book book) {
        List<Book> family = new ArrayList<>();
        family.add(book);
        family.addAll(siblings(book));
        return family;
    }

    /** The books one or two links away from this one. */
    Set<Long> linkedFrom(Book book) {
        Set<Long> out = new LinkedHashSet<>(SbpBookNames.targets(book));
        for (Long id : List.copyOf(out)) {
            Book next = byId.get(id);
            if (next == null) {
                continue;
            }
            for (Long far : SbpBookNames.targets(next)) {
                if (far != book.id()) {
                    out.add(far);
                }
            }
        }
        return out;
    }

    /** The column of {@code from} that points at {@code to}. */
    static @Nullable BookCol link(Book from, Book to) {
        for (BookCol col : from.cols()) {
            if (col.kind() == Kind.REF && col.target() != null && col.target() == to.id()) {
                return col;
            }
        }
        return null;
    }

    @Nullable
    Hit lookup(Book book, String value, By by) {
        return lookup(book, value, by, null);
    }

    /**
     * The row of the book a value counts in.
     *
     * @param kind the key of the column of the book that holds the kind of code the value is written in; null — the
     *     own code of the book
     */
    @Nullable
    Hit lookup(Book book, String value, By by, @Nullable String kind) {
        Index index = SbpMemo.of(indexes, book.id(), () -> new Index(book));
        return index.lookup(value, by, kind);
    }

    /** The value is a code written without the zeros in front that the book has it with ("394" for "00394"). */
    boolean lostZero(Book book, String value) {
        if (!DIGITS.matcher(value).matches()) {
            return false;
        }
        return SbpMemo.of(indexes, book.id(), () -> new Index(book)).lostZero(value);
    }

    static String value(Book book, BookRow row, Pattern colName) {
        for (BookCol col : book.cols()) {
            if (colName.matcher(col.name()).find()) {
                return SbpText.trim(row.vals().getOrDefault(col.key(), ""));
            }
        }
        return "";
    }

    /** One book ready for the search of values. */
    private final class Index {

        private final Set<String> codes = new HashSet<>();
        private final Set<Integer> lengths = new HashSet<>();
        private final Map<String, String> names = new HashMap<>();
        private final Map<String, String> loose = new HashMap<>();
        // The kinds of code of the book: the key of the column — a code of the kind — the code of its row.
        private final Map<String, Map<String, String>> kinds = new java.util.LinkedHashMap<>();

        Index(Book book) {
            for (BookRow row : book.rows()) {
                codes.add(row.code());
                lengths.add(row.code().length());
            }
            List<BookCol> parents = new ArrayList<>();
            for (BookCol col : book.cols()) {
                Long target = col.target();
                if (col.kind() == Kind.REF && target != null && target != book.id() && byId.containsKey(target)) {
                    parents.add(col);
                }
            }
            for (BookRow row : book.rows()) {
                for (String alias : aliases(book, row, parents)) {
                    String exact = SbpText.normName(alias);
                    if (!exact.isEmpty()) {
                        names.putIfAbsent(exact, row.code());
                    }
                }
            }
            for (BookRow row : book.rows()) {
                for (String alias : aliases(book, row, parents)) {
                    String wide = SbpText.normLoose(alias);
                    if (!wide.isEmpty()) {
                        loose.putIfAbsent(wide, row.code());
                    }
                }
            }
            for (BookCol col : book.cols()) {
                if (col.kind() != Kind.CODE) {
                    continue;
                }
                Map<String, String> byCode = new HashMap<>();
                for (BookRow row : book.rows()) {
                    for (String other : SbpBookNames.kindCodes(row.vals().get(col.key()))) {
                        byCode.putIfAbsent(other, row.code());
                    }
                }
                kinds.put(col.key(), byCode);
            }
        }

        /**
         * The names a row is found by: the name lists show it by (its own, or the one its links give it), and the
         * same and its own name after the name of the row its links point at ("Bank" + "Region branch" — so files
         * sign a branch).
         */
        private List<String> aliases(Book book, BookRow row, List<BookCol> parents) {
            String full = label(book, row);
            List<String> own = new ArrayList<>();
            if (!full.isEmpty()) {
                own.add(full);
            }
            if (!row.name().isEmpty()) {
                own.add(row.name());
            }
            List<String> out = new ArrayList<>();
            out.add(full);
            for (BookCol col : parents) {
                String code = row.vals().getOrDefault(col.key(), "");
                Book parent = byId.get(col.target());
                if (SbpText.blank(code) || parent == null) {
                    continue;
                }
                BookRow parentRow = row(parent, code);
                if (parentRow == null) {
                    continue;
                }
                String parentName = label(parent, parentRow);
                for (String name : own) {
                    out.add(parentName + " " + name);
                }
            }
            return out;
        }

        @Nullable
        Hit lookup(String value, By by, @Nullable String kind) {
            if (by != By.NAME) {
                Hit hit = kind == null ? null : ofKind(kinds.get(kind), value);
                if (hit == null && (kind == null || by != By.CODE)) {
                    hit = own(value);
                }
                if (hit == null && by != By.CODE) {
                    for (Map<String, String> byCode : kinds.values()) {
                        hit = ofKind(byCode, value);
                        if (hit != null) {
                            break;
                        }
                    }
                }
                if (hit != null) {
                    return hit;
                }
            }
            if (by != By.CODE && by != By.CODES) {
                String exact = SbpText.normName(value);
                String code = exact.isEmpty() ? null : names.get(exact);
                if (code != null) {
                    return new Hit(code, false, true);
                }
                String wide = SbpText.normLoose(value);
                code = wide.isEmpty() ? null : loose.get(wide);
                if (code != null) {
                    return new Hit(code, false, true);
                }
            }
            return null;
        }

        /** By the own code of the book: the code itself, or the code without zeros in front. */
        private @Nullable Hit own(String value) {
            if (codes.contains(value)) {
                return new Hit(value, false, false);
            }
            if (ZERO_LED.matcher(value).matches()) {
                String bare = LEADING_ZEROS.matcher(value).replaceFirst("");
                if (codes.contains(bare)) {
                    return new Hit(bare, false, false);
                }
            }
            return null;
        }

        /** By a code of one kind: the code itself, or the code without zeros in front. */
        private @Nullable Hit ofKind(@Nullable Map<String, String> byCode, String value) {
            if (byCode == null) {
                return null;
            }
            String code = byCode.get(value);
            if (code == null && ZERO_LED.matcher(value).matches()) {
                code = byCode.get(LEADING_ZEROS.matcher(value).replaceFirst(""));
            }
            return code == null ? null : new Hit(code, true, false);
        }

        boolean lostZero(String digits) {
            for (int length : lengths) {
                if (length > digits.length() && codes.contains("0".repeat(length - digits.length()) + digits)) {
                    return true;
                }
            }
            return false;
        }
    }
}
