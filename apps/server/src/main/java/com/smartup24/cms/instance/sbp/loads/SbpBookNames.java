package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Keys;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** The names of the rows of reference books: the full name of a row, the parts it is made of, the kinds of code of a book and the words of a family of books. */
public final class SbpBookNames {

    private SbpBookNames() {}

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
        for (String code : SbpBooks.ALT_SPLIT.split(cell)) {
            if (!code.isEmpty() && !codes.contains(code)) {
                codes.add(code);
            }
        }
        return codes;
    }

    /**
     * The name of a row built of its own name alone: the suffix (joined as the column "join" says), the purpose, the
     * type and the note in parentheses follow it. A row without a name of its own is named by its links —
     * {@link SbpBooks#label}.
     */
    static String fullName(Book book, BookRow row) {
        return fullName(book, row, SbpText.trim(row.name()));
    }

    /**
     * The same with the name the row goes by given from outside.
     *
     * @param own the own name of the row, or the name of the row its link points at when it has none
     */
    static String fullName(Book book, BookRow row, String own) {
        String name = own;
        String suffix = SbpBooks.value(book, row, SbpBooks.SUFFIX);
        if (!suffix.isEmpty()) {
            String join = SbpBooks.value(book, row, SbpBooks.JOIN);
            if (name.isEmpty()) {
                name = suffix;
            } else if (join.equals(SbpBooks.JOIN_TIGHT)) {
                name = name + suffix;
            } else if (join.equals(SbpBooks.JOIN_HYPHEN)) {
                name = name + "-" + suffix;
            } else {
                name = name + " " + suffix;
            }
        }
        for (Pattern part : List.of(SbpBooks.PURPOSE, SbpBooks.TYPE)) {
            String value = SbpBooks.value(book, row, part);
            if (!value.isEmpty()) {
                name = name.isEmpty() ? value : name + " " + value;
            }
        }
        String note = SbpBooks.value(book, row, SbpBooks.NOTE);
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
        return List.of(SbpBooks.SUFFIX, SbpBooks.PURPOSE, SbpBooks.TYPE, SbpBooks.NOTE);
    }

    static List<Long> targets(Book book) {
        List<Long> targets = new ArrayList<>();
        for (BookCol col : book.cols()) {
            Long target = col.target();
            if (col.kind() == Kind.REF && target != null && target != book.id() && !targets.contains(target)) {
                targets.add(target);
            }
        }
        return targets;
    }

    static List<String> familyWords(String name) {
        List<String> words = new ArrayList<>();
        for (String word : SbpText.nameWords(name)) {
            if (!SbpBooks.FAMILY_GENERIC.contains(word)
                    && !SbpBooks.DIGITS.matcher(word).matches()) {
                words.add(word);
            }
        }
        return words;
    }

    static boolean subset(List<String> part, List<String> whole) {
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

    static Keys keysOf(Book book) {
        List<String> main = new ArrayList<>();
        List<String> extra = new ArrayList<>();
        Matcher inside = SbpBooks.PARENTHESES.matcher(book.name());
        int from = 0;
        while (inside.find()) {
            take(book.name().substring(from, inside.start()), false, main, extra);
            take(inside.group(), true, main, extra);
            from = inside.end();
        }
        take(book.name().substring(from), false, main, extra);
        return new Keys(book, main, extra);
    }

    static void take(String part, boolean inParentheses, List<String> main, List<String> extra) {
        for (String word : SbpText.tokens(part)) {
            if (SbpBooks.GENERIC.contains(word) || main.contains(word) || extra.contains(word)) {
                continue;
            }
            if (SbpBooks.DIGITS.matcher(word).matches()) {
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
}
