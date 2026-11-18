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
import com.smartup24.cms.instance.sbp.loads.SbpColumns.Target;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Info;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Key;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Level;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The cuts of reports. A cut is a reference book in one of its roles; a load reaches it when a link column of the
 * load stands in that role and points at the book itself or at a book one or two links away from it, or when the
 * whole file belongs to one row of the book. A book whose roles are in use is also a cut by itself, in any role:
 * every load reaches it by its own column, whatever role the column stands in — a plan kept by the district a
 * loan goes to and a plan kept by the district of the borrower then stand in the rows of one "District". A report
 * takes one field per book: the role is chosen at the field, the book in any role by default when it is offered.
 */
final class SbpDims {

    /** The key of a cut: the number of a book, "book:role" for a role added to it, "book:all" for any role. */
    static final Pattern DIM = Pattern.compile("[1-9]\\d{0,17}(:([1-9]\\d{0,17}|all))?");

    /** The role of the cut "the book in any role": no role of a book has this number. */
    static final long ANY_ROLE = -1;

    private static final String ANY = "all";

    /** The key of the path "the whole file belongs to". */
    static final String PATH_CONST = "const";

    private static final char ARROW = '→';
    private static final char QUOTE_OPEN = '«';
    private static final char QUOTE_CLOSE = '»';

    /** The book and the role of a cut; {@code roleId} 0 — the main role. */
    record Dim(long bookId, long roleId) {}

    /** A step from a row of a book to the row its link column points at. */
    record Hop(long bookId, String colKey) {}

    /**
     * A way from a load to a cut.
     *
     * @param key tells the paths of one load to one cut apart: the letters of the column and the links after it
     * @param letter the letters of the column the way starts at; null — the whole file belongs to one row
     * @param constCode the code of that row; null — the way starts at a column
     * @param label the column and the links in words; empty for "the whole file"
     */
    record Path(String key, @Nullable String letter, List<Hop> hops, @Nullable String constCode, String label) {

        boolean whole() {
            return constCode != null;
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

    /** A role a person added to a book, with the book. */
    record RoleOf(Book book, BookRole role) {}

    private final SbpBooks books;
    private final List<Source> sources;
    private final Map<Long, RoleOf> roles = new HashMap<>();
    // The cuts of a report are read by several requests at once: what they work out on the way is kept in
    // concurrent maps through SbpMemo, and the list set later is volatile.
    private final ConcurrentMap<String, List<Path>> paths = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, List<String>> options = new ConcurrentHashMap<>();
    private volatile @Nullable List<String> levelDims;

    SbpDims(SbpBooks books, List<Source> sources) {
        this.books = books;
        this.sources = sources;
        for (Book book : books.all()) {
            for (BookRole role : book.roles()) {
                roles.put(role.id(), new RoleOf(book, role));
            }
        }
    }

    static String key(long bookId, long roleId) {
        if (roleId == ANY_ROLE) {
            return bookId + ":" + ANY;
        }
        return roleId == 0 ? String.valueOf(bookId) : bookId + ":" + roleId;
    }

    static Dim parse(String dk) {
        int split = dk.indexOf(':');
        if (split < 0) {
            return new Dim(Long.parseLong(dk), 0);
        }
        String role = dk.substring(split + 1);
        return new Dim(Long.parseLong(dk.substring(0, split)), role.equals(ANY) ? ANY_ROLE : Long.parseLong(role));
    }

    /** The cut is a book in any role. */
    static boolean anyRole(String dk) {
        return dk.endsWith(":" + ANY);
    }

    /**
     * The key what the whole file belongs to is kept by: a file is tied to a row of a book, not to a role, so the
     * book in any role reads the tie of its main role.
     */
    static String wholeKey(String dk) {
        return anyRole(dk) ? key(parse(dk).bookId(), 0) : dk;
    }

    /** The book of a cut; null — it is gone. */
    @Nullable Book book(String dk) {
        return books.book(parse(dk).bookId());
    }

    @Nullable RoleOf role(long roleId) {
        return roles.get(roleId);
    }

    /** A cut whose book, and whose role when it has one, are still there. */
    boolean valid(String dk) {
        Dim dim = parse(dk);
        return books.book(dim.bookId()) != null && (dim.roleId() <= 0 || roles.containsKey(dim.roleId()));
    }

    /** The name of the role of a cut; empty — the main role has no name, or the cut is the book in any role. */
    String roleName(String dk) {
        Dim dim = parse(dk);
        if (dim.roleId() == ANY_ROLE) {
            return "";
        }
        if (dim.roleId() == 0) {
            Book book = books.book(dim.bookId());
            return book == null ? "" : book.mainRole();
        }
        RoleOf role = roles.get(dim.roleId());
        return role == null ? "?" : role.role().name();
    }

    /** The name of the book of a cut; "?" — it is gone. */
    String bookName(String dk) {
        Book book = book(dk);
        return book == null ? "?" : book.name();
    }

    /** The book, or a book of its family, has roles turned on. */
    boolean rolesEnabled(Book book) {
        for (Book member : books.family(book)) {
            if (member.rolesOn()) {
                return true;
            }
        }
        return false;
    }

    /** The ways from a load to a cut, the shortest first; at equal length the one through a sibling of the book. */
    List<Path> pathsFor(Source source, String dk) {
        return SbpMemo.of(paths, source.id() + "|" + dk, () -> findPaths(source, dk));
    }

    private List<Path> findPaths(Source source, String dk) {
        Dim dim = parse(dk);
        if (dim.roleId() == ANY_ROLE) {
            return anyRolePaths(source, dim.bookId());
        }
        List<Path> out = new ArrayList<>();
        String whole = source.constKeys().get(dk);
        if (whole != null) {
            out.add(new Path(PATH_CONST, null, List.of(), whole, ""));
        }
        for (Column column : source.columns()) {
            Target target = Target.of(column.role());
            if (target == null || target.roleId() != dim.roleId()) {
                continue;
            }
            Book first = books.book(target.bookId());
            if (first == null) {
                continue;
            }
            String head = column.letters() + " " + QUOTE_OPEN + column.name() + QUOTE_CLOSE;
            if (first.id() == dim.bookId()) {
                out.add(new Path(column.letters(), column.letters(), List.of(), null, head));
            }
            for (BookCol link : first.cols()) {
                Long linked = link.target();
                if (link.kind() != Kind.REF || linked == null) {
                    continue;
                }
                String through = head + " " + ARROW + " " + QUOTE_OPEN + first.name() + QUOTE_CLOSE + " " + ARROW + " ";
                if (linked == dim.bookId()) {
                    out.add(new Path(
                            column.letters() + ">" + link.key(),
                            column.letters(),
                            List.of(new Hop(first.id(), link.key())),
                            null,
                            through + link.name()));
                }
                Book second = books.book(linked);
                if (second == null || second.id() == first.id()) {
                    continue;
                }
                for (BookCol far : second.cols()) {
                    Long farTarget = far.target();
                    if (far.kind() == Kind.REF && farTarget != null && farTarget == dim.bookId()) {
                        out.add(new Path(
                                column.letters() + ">" + link.key() + ">" + far.key(),
                                column.letters(),
                                List.of(new Hop(first.id(), link.key()), new Hop(second.id(), far.key())),
                                null,
                                through + QUOTE_OPEN + second.name() + QUOTE_CLOSE + " " + ARROW + " " + far.name()));
                    }
                }
            }
        }
        Book target = books.book(dim.bookId());
        Set<Long> siblings = new HashSet<>();
        if (target != null) {
            books.siblings(target).forEach(sibling -> siblings.add(sibling.id()));
        }
        out.sort(Comparator.comparingInt(path -> rank(path, siblings)));
        return List.copyOf(out);
    }

    /**
     * The ways from a load to a book in any role: the ways of every role the columns of the loads stand in. A
     * shorter way goes first; of equal ones — the way in the role more loads have a way in, so a file with two
     * columns of the book goes by the column other files go by too. A way through a role says the role.
     */
    private List<Path> anyRolePaths(Source source, long bookId) {
        Book target = books.book(bookId);
        Set<Long> siblings = new HashSet<>();
        if (target != null) {
            books.siblings(target).forEach(sibling -> siblings.add(sibling.id()));
        }
        record Ranked(Path path, int rank, int loads) {}
        List<Ranked> ranked = new ArrayList<>();
        for (long roleId : rolesInUse()) {
            String dk = key(bookId, roleId);
            int loads = 0;
            for (Source other : sources) {
                loads += pathsFor(other, dk).isEmpty() ? 0 : 1;
            }
            String role = roleName(dk);
            for (Path path : pathsFor(source, dk)) {
                Path said = path.whole() || role.isEmpty()
                        ? path
                        : new Path(path.key(), path.letter(), path.hops(), null, path.label() + " (" + role + ")");
                ranked.add(new Ranked(said, rank(path, siblings), loads));
            }
        }
        ranked.sort(Comparator.comparingInt(Ranked::rank).thenComparingInt(one -> -one.loads()));
        return ranked.stream().map(Ranked::path).toList();
    }

    /** The main role and the roles the columns of the loads stand in, in the order the loads name them. */
    private List<Long> rolesInUse() {
        List<Long> roleIds = new ArrayList<>();
        roleIds.add(0L);
        for (Source source : sources) {
            for (Column column : source.columns()) {
                Target target = Target.of(column.role());
                if (target != null && !roleIds.contains(target.roleId())) {
                    roleIds.add(target.roleId());
                }
            }
        }
        return roleIds;
    }

    /** A direct column, then a link through a sibling of the book, then a link through another book. */
    private static int rank(Path path, Set<Long> siblings) {
        int hops = path.hops().size();
        return hops * 2 + (hops > 0 && !siblings.contains(path.hops().getFirst().bookId()) ? 1 : 0);
    }

    /** The path of a load to a cut: the one chosen in the report when the load still has it, else the shortest. */
    @Nullable Path chosenPath(Source source, String dk, Spec spec) {
        List<Path> found = pathsFor(source, dk);
        if (found.isEmpty()) {
            return null;
        }
        Level level = spec.levels() == null ? null : spec.levels().get(dk);
        String wanted =
                level == null || level.paths() == null ? null : level.paths().get(String.valueOf(source.id()));
        if (wanted != null) {
            for (Path path : found) {
                if (path.key().equals(wanted)) {
                    return path;
                }
            }
        }
        return found.getFirst();
    }

    /**
     * The roles a book may be taken in: the main one when a load has a way to it or exactly one row of the book fits
     * a load; an added one when a column of a load stands in it and leads to the book.
     */
    List<String> dimOptions(Book book) {
        return SbpMemo.of(options, book.id(), () -> {
            List<Long> roleIds = new ArrayList<>(rolesInUse());
            roleIds.remove(Long.valueOf(0));
            List<String> out = new ArrayList<>();
            String main = key(book.id(), 0);
            for (Source source : sources) {
                List<?> fit = source.candidates().get(book.id());
                if (!pathsFor(source, main).isEmpty() || (fit != null && fit.size() == 1)) {
                    out.add(main);
                    break;
                }
            }
            for (Long roleId : roleIds) {
                String dk = key(book.id(), roleId);
                for (Source source : sources) {
                    if (!pathsFor(source, dk).isEmpty()) {
                        out.add(dk);
                        break;
                    }
                }
            }
            // Two roles and more are in use: the book is offered in any role too, and stands first.
            if (out.size() > 1) {
                out.addFirst(key(book.id(), ANY_ROLE));
            }
            return List.copyOf(out);
        });
    }

    /**
     * The role a book is taken in by default: any role when the book is offered so; else the one most files have a
     * direct column for (of the book or of its sibling), then the one most files have any way for, then the main
     * one.
     */
    String defaultDim(Book book, List<String> dims) {
        String any = key(book.id(), ANY_ROLE);
        if (dims.contains(any)) {
            return any;
        }
        List<Book> family = books.family(book);
        List<String> ordered = new ArrayList<>(dims);
        ordered.sort(Comparator.<String>comparingInt(dk -> -direct(family, dk))
                .thenComparingInt(dk -> -any(dk))
                .thenComparingInt(dk -> parse(dk).roleId() == 0 ? 0 : 1));
        return ordered.getFirst();
    }

    private int direct(List<Book> family, String dk) {
        long roleId = parse(dk).roleId();
        int files = 0;
        for (Source source : sources) {
            boolean has = false;
            for (Book member : family) {
                for (Path path : pathsFor(source, key(member.id(), roleId))) {
                    has |= !path.whole() && path.hops().isEmpty();
                }
            }
            files += has ? 1 : 0;
        }
        return files;
    }

    private int any(String dk) {
        int files = 0;
        for (Source source : sources) {
            files += pathsFor(source, dk).isEmpty() ? 0 : 1;
        }
        return files;
    }

    /** The cuts reports offer: one per book, in its role by default. */
    List<String> levelDims() {
        List<String> known = levelDims;
        if (known == null) {
            known = new ArrayList<>();
            for (Book book : books.all()) {
                List<String> dims = dimOptions(book);
                if (!dims.isEmpty()) {
                    known.add(defaultDim(book, dims));
                }
            }
            levelDims = known;
        }
        return known;
    }

    /**
     * The book the main role of a cut goes through when no load has a direct column for it: the one most loads go
     * through; empty — a load has a direct column, or none goes by a link.
     */
    String mainVia(Book book, Spec spec) {
        Map<String, Integer> through = new HashMap<>();
        List<String> order = new ArrayList<>();
        String main = key(book.id(), 0);
        for (Source source : sources) {
            Path path = chosenPath(source, main, spec);
            if (path == null || path.whole()) {
                continue;
            }
            if (path.hops().isEmpty()) {
                return "";
            }
            Book first = books.book(path.hops().getFirst().bookId());
            String name = first == null ? "?" : first.name();
            if (through.merge(name, 1, Integer::sum) == 1) {
                order.add(name);
            }
        }
        String best = "";
        int most = 0;
        for (String name : order) {
            int files = through.getOrDefault(name, 0);
            if (files > most) {
                most = files;
                best = name;
            }
        }
        return best;
    }

    /**
     * What a row of a file comes to by a path. An empty key is looked for in the spare column of the load: its
     * value is searched in the book of the key column, by code or by name, and the links go on from there.
     *
     * @param fallback the letters of the spare column set for the cut itself; null — none
     */
    Resolved resolve(FileRow row, Info info, Path path, Book target, @Nullable String fallback) {
        String code;
        String whole = path.constCode();
        if (whole != null) {
            code = whole;
        } else {
            Integer at = info.keyAt.get(path.letter());
            Key key = at == null ? null : row.keys[at];
            String spare = fallback;
            if (spare == null && key != null && key.refId != null && key.empty) {
                spare = info.fallbacks.get(key.dk);
            }
            if (key == null || key.empty) {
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
     * The links that lead from a row of a book to its row in another book: none for the book itself, else one or
     * two link columns; null — the books are not tied, or are tied further than two links away.
     */
    @Nullable List<Hop> way(Book from, long toBookId) {
        if (from.id() == toBookId) {
            return List.of();
        }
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
    @Nullable String follow(String code, List<Hop> hops, Book target) {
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
