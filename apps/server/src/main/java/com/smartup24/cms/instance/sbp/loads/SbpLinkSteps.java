package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpLinksViews.FieldLine;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** The steps of a way from a column of a file through the links of reference books: where it ends, whether it repeats itself, how it is told in words. */
public final class SbpLinkSteps {

    private SbpLinkSteps() {}

    /** The book a way from a book ends at; null — the way has no step, or a step is no link column of its book. */
    static @Nullable Book end(Book from, List<String> hops, SbpBooks books) {
        Book at = from;
        for (String key : hops) {
            BookCol col = col(at, key);
            Long target = col == null || col.kind() != Kind.REF ? null : col.target();
            Book next = target == null ? null : books.book(target);
            if (next == null) {
                return null;
            }
            at = next;
        }
        return hops.isEmpty() ? null : at;
    }

    /**
     * Whether a way walks a link column that leads into its own book more than once. Such a step is taken once in
     * a way: taken again it only puts the same book under itself, on and on, and a person cannot tell the ways
     * apart.
     */
    static boolean repeatsOwnStep(Book from, List<String> hops, SbpBooks books) {
        Set<String> own = new HashSet<>();
        Book at = from;
        for (String key : hops) {
            BookCol col = col(at, key);
            Long target = col == null ? null : col.target();
            Book next = target == null ? null : books.book(target);
            if (next == null) {
                return false;
            }
            if (next.id() == at.id() && !own.add(key)) {
                return true;
            }
            at = next;
        }
        return false;
    }

    /** The place of every step of a way among the link columns of its book. */
    static List<Integer> places(Book from, List<String> hops, SbpBooks books) {
        List<Integer> places = new ArrayList<>();
        Book at = from;
        for (String key : hops) {
            BookCol col = col(at, key);
            places.add(col == null ? Integer.MAX_VALUE : at.cols().indexOf(col));
            Long target = col == null ? null : col.target();
            Book next = target == null ? null : books.book(target);
            if (next == null) {
                break;
            }
            at = next;
        }
        return places;
    }

    static int compare(List<Integer> one, List<Integer> other) {
        for (int at = 0; at < Math.min(one.size(), other.size()); at++) {
            int byPlace = Integer.compare(one.get(at), other.get(at));
            if (byPlace != 0) {
                return byPlace;
            }
        }
        return Integer.compare(one.size(), other.size());
    }

    static @Nullable BookCol col(Book book, @Nullable String key) {
        for (BookCol col : book.cols()) {
            if (col.key().equals(key)) {
                return col;
            }
        }
        return null;
    }

    /** A way in words: every book on it and the link column it leaves the book by. */
    static String wayWords(Book from, List<String> hops, SbpBooks books) {
        StringBuilder words = new StringBuilder();
        Book at = from;
        for (String key : hops) {
            BookCol col = col(at, key);
            words.append(words.isEmpty() ? "" : " → ")
                    .append('«')
                    .append(at.name())
                    .append("» → ")
                    .append(col == null ? "?" : col.name());
            Long target = col == null ? null : col.target();
            Book next = target == null ? null : books.book(target);
            if (next == null) {
                break;
            }
            at = next;
        }
        return words.toString();
    }

    static String name(Book book, long roleId, Map<Long, String> roleNames) {
        return roleId == 0 ? SbpBooks.fieldName(book) : roleNames.getOrDefault(roleId, "?");
    }

    static void way(Map<String, FieldLine> fields, String key, String name, String book, String way) {
        FieldLine line = fields.computeIfAbsent(key, id -> new FieldLine(name, book, new ArrayList<>()));
        line.ways().add(way);
    }
}
