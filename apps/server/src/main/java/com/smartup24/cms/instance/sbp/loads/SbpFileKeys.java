package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * "The whole file belongs to": a file has no column for a reference book, yet all its rows are of one row of that
 * book. The row is looked for where a person names it: in the name of the file, in the name of the sheet, on a
 * floor of the header most columns share, in the cells above the table. A row fits by its name (all its words in a
 * row, a long word may differ by one letter, Latin spelling is read as Cyrillic) or by its code (not a short number).
 * The program sets the key only when exactly one row of the book fits and the file has no way to the book by its
 * own columns. The rules are those of the prototype, in the same order.
 */
public final class SbpFileKeys {

    /** Where a row was found: the name of the file. */
    public static final String WHERE_FILE = "file";

    /** Where a row was found: the name of the sheet. */
    public static final String WHERE_SHEET = "sheet";

    /** Where a row was found: a floor of the header that half of the columns and more share. */
    public static final String WHERE_FLOOR = "floor";

    /** Where a row was found: a cell above the table; its address follows the colon. */
    public static final String WHERE_ABOVE = "above:";

    private static final Pattern FILE_TAIL = Pattern.compile("\\.xlsx?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HAS_NOT_DIGIT = Pattern.compile("[^0-9]");
    private static final Set<String> NAME_STOP = SbpText.wordSet("key.stop");
    private static final int CODE_DIGITS_MIN = 4;
    private static final int LONE_WORD_MIN = 6;

    private SbpFileKeys() {}

    /** A place a row of a book is looked for in. */
    public record Place(String where, String text) {}

    /**
     * A row of a book that fits a load.
     *
     * @param name the full name of the row
     * @param where the places it was found in, see the WHERE constants
     */
    public record Candidate(long bookId, String code, String name, List<String> where) {}

    /**
     * The places of a load.
     *
     * @param loaded the columns that are loaded
     * @param above the text cells above the header
     */
    public static List<Place> places(String fileName, String sheet, List<Column> loaded, List<Above> above) {
        List<Place> places = new ArrayList<>();
        places.add(new Place(WHERE_FILE, FILE_TAIL.matcher(fileName).replaceFirst("")));
        places.add(new Place(WHERE_SHEET, sheet));
        for (String floor : sharedFloors(loaded.stream().map(Column::fileName).toList())) {
            places.add(new Place(WHERE_FLOOR, floor));
        }
        for (Above cell : above) {
            places.add(new Place(WHERE_ABOVE + cell.cell(), cell.text()));
        }
        return places;
    }

    /** The floors of a header that half of the columns and more share, and not fewer than two of them. */
    static List<String> sharedFloors(List<String> names) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String name : names) {
            Set<String> floors = new LinkedHashSet<>();
            for (String floor : SbpText.floors(name)) {
                String trimmed = SbpText.trim(floor);
                if (!trimmed.isEmpty()) {
                    floors.add(trimmed);
                }
            }
            floors.forEach(floor -> counts.merge(floor, 1, Integer::sum));
        }
        List<String> shared = new ArrayList<>();
        counts.forEach((floor, count) -> {
            if (count >= 2 && count * 2 >= names.size()) {
                shared.add(floor);
            }
        });
        return shared;
    }

    /** Every row of every book that fits one of the places, in the order of the books and of their rows. */
    public static List<Candidate> candidates(List<Place> places, SbpBooks books) {
        List<List<String>> texts = new ArrayList<>();
        for (Place place : places) {
            texts.add(SbpText.nameWords(place.text()));
        }
        Map<String, Candidate> found = new LinkedHashMap<>();
        for (Book book : books.all()) {
            for (BookRow row : book.rows()) {
                String fullName = SbpBookNames.fullName(book, row);
                List<String> code = SbpText.nameWords(row.code());
                List<String> name = new ArrayList<>();
                for (String word : SbpText.nameWords(fullName)) {
                    if (!NAME_STOP.contains(word)) {
                        name.add(word);
                    }
                }
                boolean codeOk = code.stream()
                                .anyMatch(word -> HAS_NOT_DIGIT.matcher(word).find())
                        || String.join("", code).length() >= CODE_DIGITS_MIN;
                boolean nameOk =
                        name.size() >= 2 || (name.size() == 1 && name.getFirst().length() >= LONE_WORD_MIN);
                for (int at = 0; at < places.size(); at++) {
                    List<String> words = texts.get(at);
                    if (words.isEmpty()) {
                        continue;
                    }
                    if (!(codeOk && inARow(code, words)) && !(nameOk && inARow(name, words))) {
                        continue;
                    }
                    String where = places.get(at).where();
                    Candidate known = found.computeIfAbsent(
                            book.id() + ":" + row.code(),
                            key -> new Candidate(book.id(), row.code(), fullName, new ArrayList<>()));
                    if (!known.where().contains(where)) {
                        known.where().add(where);
                    }
                }
            }
        }
        return List.copyOf(found.values());
    }

    /** The rows of one book among the candidates. */
    public static List<Candidate> of(List<Candidate> candidates, long bookId) {
        return candidates.stream()
                .filter(candidate -> candidate.bookId() == bookId)
                .toList();
    }

    /**
     * Whether the columns of a load lead to a book by its main role: a column points at the book itself, or at a
     * book one or two links away from it.
     */
    public static boolean hasPath(List<Column> loaded, Book book, SbpBooks books) {
        for (Column column : loaded) {
            Target target = Target.of(column.role());
            if (target == null || target.roleId() != 0) {
                continue;
            }
            Book from = books.book(target.bookId());
            if (from == null) {
                continue;
            }
            if (from.id() == book.id() || books.linkedFrom(from).contains(book.id())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The keys the program sets by itself: for every book that has no key yet and no way to it by the columns of the
     * load, the row that fits — when exactly one does.
     *
     * @param known the books the load already has a key in, or a key taken away by hand
     */
    public static List<Candidate> guess(
            List<Column> loaded, List<Candidate> candidates, Set<Long> known, SbpBooks books) {
        List<Candidate> keys = new ArrayList<>();
        for (Book book : books.all()) {
            if (known.contains(book.id()) || hasPath(loaded, book, books)) {
                continue;
            }
            List<Candidate> fit = of(candidates, book.id());
            if (fit.size() == 1) {
                keys.add(fit.getFirst());
            }
        }
        return keys;
    }

    /** All the words of {@code part} stand in {@code whole} one after another. */
    private static boolean inARow(List<String> part, List<String> whole) {
        if (part.isEmpty() || part.size() > whole.size()) {
            return false;
        }
        for (int from = 0; from + part.size() <= whole.size(); from++) {
            boolean same = true;
            for (int at = 0; at < part.size() && same; at++) {
                same = SbpText.wordEq(part.get(at), whole.get(from + at));
            }
            if (same) {
                return true;
            }
        }
        return false;
    }
}
