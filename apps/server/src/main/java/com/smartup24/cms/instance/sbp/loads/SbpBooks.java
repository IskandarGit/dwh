package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.SbpMemo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The reference books as the guesses of a load see them: every live book with its columns, rows and roles, held in
 * memory while one sheet is looked at. A value of a file is looked for in a book by code, by another code of the
 * row, or by name — exact first, loose next. A book may list its rows under several kinds of code: besides the own
 * code of a row, a column of the book marked as a kind of code holds the code the row goes by elsewhere.
 */
public final class SbpBooks {

    private static final Pattern ALT_CODES = SbpText.pattern("book.alt.codes", true);
    private static final Pattern REPORT_BRANCH = SbpText.pattern("book.report.branch", true);
    private static final Pattern SUFFIX = SbpText.pattern("book.suffix", true);
    private static final Pattern JOIN = SbpText.pattern("book.join", true);
    private static final Pattern PURPOSE = SbpText.pattern("book.purpose", true);
    private static final Pattern TYPE = SbpText.pattern("book.type", true);
    private static final Pattern NOTE = SbpText.pattern("book.note", true);
    private static final String JOIN_TIGHT = SbpText.word("join.tight");
    private static final String JOIN_HYPHEN = SbpText.word("join.hyphen");
    private static final Pattern ALT_SPLIT = Pattern.compile("[;,\\s\\u00a0]+");
    private static final Pattern ZERO_LED = Pattern.compile("0+\\d+");
    private static final Pattern LEADING_ZEROS = Pattern.compile("^0+");
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern PARENTHESES = Pattern.compile("\\([^)]*\\)");
    private static final Set<String> GENERIC = SbpText.wordSet("generic");
    private static final Set<String> FAMILY_GENERIC = SbpText.wordSet("family.generic");

    /**
     * How a value is looked for: by the code of the kind the column of the file names (the own code of the book
     * when it names none), by a code of any kind, by name, or by anything.
     */
    public enum By {
        CODE,
        CODES,
        NAME,
        ANY
    }

    /** What a column of a book holds, as far as a load cares; CODE — another kind of code of the row. */
    public enum Kind {
        TEXT,
        REF,
        CODE,
        OTHER
    }

    /**
     * @param key the key of the column's value in a row
     * @param target the book a REF column points at
     */
    public record BookCol(String key, String name, Kind kind, @Nullable Long target) {}

    /** A row of a book; {@code vals} holds the values of its columns as texts. */
    public record BookRow(String code, String name, Map<String, String> vals) {}

    /** A role a person added to a book. */
    public record BookRole(long id, String name) {}

    public record Book(
            long id,
            String name,
            int codeLen,
            String mainRole,
            boolean rolesOn,
            List<BookCol> cols,
            List<BookRow> rows,
            List<BookRole> roles) {}

    /**
     * A row found for a value.
     *
     * @param code the code of the row the value counts in
     * @param alt found by another code of the row, not by its own
     * @param byName found by name
     */
    public record Hit(String code, boolean alt, boolean byName) {}

    /** The words of the name of a book a header is matched with: the main ones and the ones in parentheses. */
    record Keys(Book book, List<String> main, List<String> extra) {}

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

    public @Nullable Book book(long id) {
        return byId.get(id);
    }

    @Nullable BookRow row(Book book, String code) {
        return SbpMemo.of(rowsByCode, book.id(), () -> {
                    Map<String, BookRow> rows = new HashMap<>();
                    for (BookRow row : book.rows()) {
                        rows.putIfAbsent(row.code(), row);
                    }
                    return rows;
                })
                .get(code);
    }

    /** The value of a column of the row with this code; null — the book has no such row. */
    @Nullable String value(Book book, String code, String colKey) {
        BookRow row = row(book, code);
        return row == null ? null : SbpText.trim(row.vals().getOrDefault(colKey, ""));
    }

    List<Keys> keys() {
        List<Keys> known = keys;
        if (known == null) {
            known = books.stream().map(SbpBooks::keysOf).toList();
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
            List<String> mine = familyWords(book.name());
            if (mine.isEmpty()) {
                return List.of();
            }
            List<Book> found = new ArrayList<>();
            for (Book other : books) {
                if (other.id() == book.id()) {
                    continue;
                }
                List<String> theirs = familyWords(other.name());
                if (subset(mine, theirs) || subset(theirs, mine)) {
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
        Set<Long> out = new LinkedHashSet<>(targets(book));
        for (Long id : List.copyOf(out)) {
            Book next = byId.get(id);
            if (next == null) {
                continue;
            }
            for (Long far : targets(next)) {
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

    @Nullable Hit lookup(Book book, String value, By by) {
        return lookup(book, value, by, null);
    }

    /**
     * The row of the book a value counts in.
     *
     * @param kind the key of the column of the book that holds the kind of code the value is written in; null — the
     *     own code of the book
     */
    @Nullable Hit lookup(Book book, String value, By by, @Nullable String kind) {
        Index index = SbpMemo.of(indexes, book.id(), () -> new Index(book));
        return index.lookup(value, by, kind);
    }

    /** The columns of the book that hold other kinds of code, in the order of the book. */
    public static List<BookCol> kinds(Book book) {
        return book.cols().stream().filter(col -> col.kind() == Kind.CODE).toList();
    }

    /** The codes a cell of a kind of code holds: one, or several through a semicolon, a comma or a space. */
    public static List<String> kindCodes(@Nullable String cell) {
        List<String> codes = new ArrayList<>();
        if (cell == null) {
            return codes;
        }
        for (String code : ALT_SPLIT.split(cell)) {
            if (!code.isEmpty() && !codes.contains(code)) {
                codes.add(code);
            }
        }
        return codes;
    }

    /** The value is a code written without the zeros in front that the book has it with ("394" for "00394"). */
    boolean lostZero(Book book, String value) {
        if (!DIGITS.matcher(value).matches()) {
            return false;
        }
        return SbpMemo.of(indexes, book.id(), () -> new Index(book)).lostZero(value);
    }

    /**
     * The name of a row as reports and lists show it: its own name, the suffix (joined as the column "join" says),
     * the purpose, the type and the note in parentheses.
     */
    static String fullName(Book book, BookRow row) {
        String name = SbpText.trim(row.name());
        String suffix = value(book, row, SUFFIX);
        if (!suffix.isEmpty()) {
            String join = value(book, row, JOIN);
            if (name.isEmpty()) {
                name = suffix;
            } else if (join.equals(JOIN_TIGHT)) {
                name = name + suffix;
            } else if (join.equals(JOIN_HYPHEN)) {
                name = name + "-" + suffix;
            } else {
                name = name + " " + suffix;
            }
        }
        for (Pattern part : List.of(PURPOSE, TYPE)) {
            String value = value(book, row, part);
            if (!value.isEmpty()) {
                name = name.isEmpty() ? value : name + " " + value;
            }
        }
        String note = value(book, row, NOTE);
        if (!note.isEmpty()) {
            name = name.isEmpty() ? note : name + " (" + note + ")";
        }
        if (!name.isEmpty() && Character.isLowerCase(name.codePointAt(0))) {
            int first = name.offsetByCodePoints(0, 1);
            return name.substring(0, first).toUpperCase(java.util.Locale.ROOT) + name.substring(first);
        }
        return name;
    }

    /**
     * The names of the columns the full name of a row is built from — the suffix, the purpose, the type and the
     * note. Of several columns named alike the full name takes the first one.
     */
    public static List<Pattern> nameParts() {
        return List.of(SUFFIX, PURPOSE, TYPE, NOTE);
    }

    private static String value(Book book, BookRow row, Pattern colName) {
        for (BookCol col : book.cols()) {
            if (colName.matcher(col.name()).find()) {
                return SbpText.trim(row.vals().getOrDefault(col.key(), ""));
            }
        }
        return "";
    }

    private static List<Long> targets(Book book) {
        List<Long> targets = new ArrayList<>();
        for (BookCol col : book.cols()) {
            Long target = col.target();
            if (col.kind() == Kind.REF && target != null && target != book.id() && !targets.contains(target)) {
                targets.add(target);
            }
        }
        return targets;
    }

    private static List<String> familyWords(String name) {
        List<String> words = new ArrayList<>();
        for (String word : SbpText.nameWords(name)) {
            if (!FAMILY_GENERIC.contains(word) && !DIGITS.matcher(word).matches()) {
                words.add(word);
            }
        }
        return words;
    }

    private static boolean subset(List<String> part, List<String> whole) {
        if (part.isEmpty()) {
            return false;
        }
        for (String word : part) {
            if (whole.stream().noneMatch(other -> SbpText.wordEq(word, other))) {
                return false;
            }
        }
        return true;
    }

    private static Keys keysOf(Book book) {
        List<String> main = new ArrayList<>();
        List<String> extra = new ArrayList<>();
        Matcher inside = PARENTHESES.matcher(book.name());
        int from = 0;
        while (inside.find()) {
            take(book.name().substring(from, inside.start()), false, main, extra);
            take(inside.group(), true, main, extra);
            from = inside.end();
        }
        take(book.name().substring(from), false, main, extra);
        return new Keys(book, main, extra);
    }

    private static void take(String part, boolean inParentheses, List<String> main, List<String> extra) {
        for (String word : SbpText.tokens(part)) {
            if (GENERIC.contains(word) || main.contains(word) || extra.contains(word)) {
                continue;
            }
            if (DIGITS.matcher(word).matches()) {
                if (word.length() >= 2) {
                    extra.add(word);
                }
            } else if (inParentheses) {
                extra.add(word);
            } else {
                main.add(word);
            }
        }
    }

    /** One book ready for the search of values. */
    private final class Index {

        private final Set<String> codes = new HashSet<>();
        private final Set<Integer> lengths = new HashSet<>();
        private final Map<String, String> names = new HashMap<>();
        private final Map<String, String> loose = new HashMap<>();
        private final Map<String, String> alt = new HashMap<>();
        private final Map<String, String> reportRow = new HashMap<>();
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
                if (col.kind() == Kind.TEXT && ALT_CODES.matcher(col.name()).find()) {
                    for (BookRow row : book.rows()) {
                        for (String other : ALT_SPLIT.split(row.vals().getOrDefault(col.key(), ""))) {
                            if (!other.isEmpty() && !codes.contains(other)) {
                                alt.putIfAbsent(other, row.code());
                            }
                        }
                    }
                }
            }
            for (BookCol col : book.cols()) {
                if (col.kind() != Kind.CODE) {
                    continue;
                }
                Map<String, String> byCode = new HashMap<>();
                for (BookRow row : book.rows()) {
                    for (String other : kindCodes(row.vals().get(col.key()))) {
                        byCode.putIfAbsent(other, row.code());
                    }
                }
                kinds.put(col.key(), byCode);
            }
            for (BookCol col : book.cols()) {
                Long target = col.target();
                boolean toItself = col.kind() == Kind.REF && target != null && target == book.id();
                // The screen of books lets no book link to itself, so there the column of the report branch is a
                // text that holds the code of a row of the same book, as the column of other codes is.
                if ((toItself || col.kind() == Kind.TEXT) && REPORT_BRANCH.matcher(col.name()).find()) {
                    for (BookRow row : book.rows()) {
                        String other = row.vals().getOrDefault(col.key(), "");
                        if (!other.isEmpty() && !other.equals(row.code()) && codes.contains(other)) {
                            reportRow.put(row.code(), other);
                        }
                    }
                }
            }
        }

        /**
         * The names a row is found by: its full name, and the same and its own name after the name of the row its
         * links point at ("Bank" + "Region branch" — so files sign a branch).
         */
        private List<String> aliases(Book book, BookRow row, List<BookCol> parents) {
            String full = fullName(book, row);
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
                String parentName = fullName(parent, parentRow);
                for (String name : own) {
                    out.add(parentName + " " + name);
                }
            }
            return out;
        }

        @Nullable Hit lookup(String value, By by, @Nullable String kind) {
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
                    return new Hit(counted(code), false, true);
                }
                String wide = SbpText.normLoose(value);
                code = wide.isEmpty() ? null : loose.get(wide);
                if (code != null) {
                    return new Hit(counted(code), false, true);
                }
            }
            return null;
        }

        /** By the own code of the book: the code itself, another code of the row, or the code without zeros in front. */
        private @Nullable Hit own(String value) {
            if (codes.contains(value)) {
                return new Hit(counted(value), false, false);
            }
            String other = alt.get(value);
            if (other != null) {
                return new Hit(other, true, false);
            }
            if (ZERO_LED.matcher(value).matches()) {
                String bare = LEADING_ZEROS.matcher(value).replaceFirst("");
                if (codes.contains(bare)) {
                    return new Hit(counted(bare), false, false);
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
            return code == null ? null : new Hit(counted(code), true, false);
        }

        boolean lostZero(String digits) {
            for (int length : lengths) {
                if (length > digits.length() && codes.contains("0".repeat(length - digits.length()) + digits)) {
                    return true;
                }
            }
            return false;
        }

        /** An office counts in the row of the branch its "report branch" column points at. */
        private String counted(String code) {
            return reportRow.getOrDefault(code, code);
        }
    }
}
