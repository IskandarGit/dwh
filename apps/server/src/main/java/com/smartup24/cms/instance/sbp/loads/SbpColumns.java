package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Keys;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Note;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What every column of a sheet holds: a link to a reference book, a number, a date, a number of a document, a text,
 * or a value the file works out from its other columns. The program guesses by the words of the header and by the
 * values of the column; a person then corrects the guess. The rules are those of the prototype the guesses were
 * tuned on, in the same order.
 */
public final class SbpColumns {

    public static final String ROLE_NUM = "num";
    public static final String ROLE_DATE = "date";
    public static final String ROLE_ID = "id";
    public static final String ROLE_TEXT = "text";
    public static final String ROLE_CALC = "calc";
    public static final String ROLE_REF = "ref:";
    public static final String BY_CODE = "code";
    public static final String BY_NAME = "name";

    /** A row with an empty cell of a link is loaded with an empty value: reports show it in the row "(empty)". */
    public static final String EMPTY_LOAD = "load";

    /** A row with an empty cell of a link is not loaded. */
    public static final String EMPTY_SKIP = "skip";

    /** An empty cell of a link takes the value of the spare column; empty there too — as {@link #EMPTY_LOAD}. */
    public static final String EMPTY_SPARE = "spare";

    /** The value of a spare column is looked for by the code, by the name or by anything of the book. */
    public static final String SPARE_BY_ANY = "any";

    /** The start of "by a kind of code" in the way a spare column is looked for: the key of the kind follows. */
    public static final String SPARE_BY_KIND = "kind:";

    /**
     * How a value is looked for in a book.
     *
     * @param kind the key of the kind of code the value is written in; null — the own code of the book
     */
    public record SpareWay(
            SbpBookParts.By by,
            @org.jspecify.annotations.Nullable String kind) {}

    /** A link guessed by the header, though the column holds long free text nothing of which is in the book. */
    public static final String NOTE_FREE_TEXT = "free_text";

    /** A link by name, though the file has a column with the codes of the same book. */
    public static final String NOTE_KEY_EXISTS = "key_exists";

    /** A link guessed by the header, though hardly any value of the column is in the book. */
    public static final String NOTE_UNFOUND = "unfound";

    /** The values were found in a sibling of the guessed book. */
    public static final String NOTE_SIBLING = "sibling";

    /** The header has no name for the column. */
    public static final String NOTE_NO_NAME = "no_name";

    private static final Pattern MEASURE_NUM = SbpText.pattern("measure.num", false);
    private static final Pattern MEASURE_DATE = SbpText.pattern("measure.date", false);
    private static final Pattern PERCENT = SbpText.pattern("percent", false);
    private static final Pattern ID = SbpText.pattern("id", false);
    static final Pattern ROLE_OF_BOOK = Pattern.compile("ref:(\\d+)(?::(\\d+))?");

    private static final Set<String> PLAIN_ROLES = Set.of(ROLE_NUM, ROLE_DATE, ROLE_ID, ROLE_TEXT);
    private static final char SIGNATURE_COLUMNS = (char) 1;
    private static final char SIGNATURE_NAME = (char) 2;

    private static final double JUNK_SHARE = 0.02;
    static final double FORMULA_SHARE = 0.5;
    static final double FREE_TEXT_SHARE = 0.5;
    static final double FREE_TEXT_FOUND = 0.05;
    static final int FREE_TEXT_CHARS = 40;
    static final int FREE_TEXT_WORDS = 3;
    static final double CODE_KEY_SHARE = 0.5;
    static final int UNFOUND_MIN = 20;
    static final double UNFOUND_SHARE = 0.2;
    static final int NONE_FOUND_MIN = 20;
    static final double SIBLING_SHARE = 0.9;
    static final double BACKUP_SHARE = 0.9;

    private SbpColumns() {}

    /** The columns of the sheet as the program guesses them. */
    public static List<Column> guess(Sheet sheet, SbpBooks books) {
        return guess(sheet, books, null);
    }

    /**
     * The columns of the sheet as the program guesses them, or as a person left them in a file with the same
     * header: {@code memo} is what was kept for the signature of this sheet. The memory is taken only whole: every
     * role in it must still be known and every named column of the sheet must be in it by its letters. A column
     * the header has no name for and the memory does not know is guessed by words.
     */
    public static List<Column> guess(Sheet sheet, SbpBooks books, @Nullable List<Column> memo) {
        List<Col> cols = found(sheet);
        boolean remembered = memo != null && remember(cols, memo, books);
        if (!remembered) {
            for (Col col : cols) {
                col.role = roleByWords(col.name, books);
            }
            SbpColumnDemotions.demoteFreeText(cols, sheet, books);
            SbpCalc.detect(cols, sheet);
            SbpColumnDemotions.demoteFormulas(cols, sheet);
        }
        SbpColumnLinkGuess.guessBy(cols, sheet, books);
        if (!remembered) {
            SbpColumnLinkGuess.guessSibling(cols, sheet, books);
            SbpColumnDemotions.demoteNameWhenCode(cols, sheet, books);
            SbpColumnDemotions.demoteUnfound(cols, sheet, books);
        }
        // A link of a new file loads the rows with an empty cell, and nothing is chosen for it by the program: no
        // row is turned down and no spare column is taken until a person says so. The links a memory of an older
        // form brought keep the rules they were kept with.
        SbpColumnLinkGuess.loadEmpty(cols);
        SbpColumnLinkGuess.guessReq(cols, sheet);
        return cols.stream().map(Col::column).toList();
    }

    /**
     * The signature of a header: the letters and the names of its named columns. A column the header has no name
     * for is left out: in a file of the same form for another period it may hold values or hold none.
     */
    public static String signature(List<Column> columns) {
        StringBuilder signature = new StringBuilder();
        for (Column column : columns) {
            if (column.junk() != null) {
                continue;
            }
            if (!signature.isEmpty()) {
                signature.append(SIGNATURE_COLUMNS);
            }
            signature.append(column.letters()).append(SIGNATURE_NAME).append(column.fileName());
        }
        return signature.toString();
    }

    /** The signature of the header of a sheet, see {@link #signature(List)}. */
    public static String signature(Sheet sheet) {
        return signature(found(sheet).stream().map(Col::column).toList());
    }

    /** Whether a role may stand at a column: a plain one, "calc" with its formula, or a live book with its role. */
    static boolean roleKnown(String role, @Nullable Formula formula, SbpBooks books) {
        Target target = Target.of(role);
        if (target == null) {
            return role.equals(ROLE_CALC) ? formula != null : PLAIN_ROLES.contains(role);
        }
        Book book = books.book(target.bookId());
        if (book == null) {
            return false;
        }
        if (target.roleId() == 0) {
            return true;
        }
        for (Book member : books.family(book)) {
            for (SbpBookParts.BookRole known : member.roles()) {
                if (known.id() == target.roleId()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Puts what the memory holds into the columns of the sheet; false — the memory does not fit and nothing is put. */
    private static boolean remember(List<Col> cols, List<Column> memo, SbpBooks books) {
        Map<String, Column> byLetters = new HashMap<>();
        for (Column kept : memo) {
            if (!roleKnown(kept.role(), kept.formula(), books) || !kindKnown(kept.role(), kept.kind(), books)) {
                return false;
            }
            byLetters.put(kept.letters(), kept);
        }
        for (Col col : cols) {
            if (col.junk == null && !byLetters.containsKey(col.letters)) {
                return false;
            }
        }
        for (Col col : cols) {
            Column kept = byLetters.get(col.letters);
            if (kept == null) {
                col.role = roleByWords(col.name, books);
                continue;
            }
            col.role = kept.role();
            col.name = kept.name();
            col.hidden = kept.hidden();
            col.formula = kept.formula();
            col.unit = kept.unit();
            col.fb = kept.fb();
            col.fbAuto = kept.fbAuto();
            col.fbSet = kept.fbSet();
            col.by = kept.by();
            col.empty = kept.empty();
            col.fbBy = kept.fbBy();
            // A link kept before the choice "when a cell is empty" was there: what the program guessed for the older
            // file is guessed anew for this one, as it always was.
            col.legacy = kept.link() && kept.empty() == null;
            col.req = kept.reqSet() || kept.empty() != null ? kept.req() : null;
            col.reqSet = kept.reqSet();
            col.sibling = kept.sibling();
            col.kind = kept.kind();
            col.measure = kept.measure();
            col.links = kept.links();
            col.inReports = kept.inReports();
        }
        return true;
    }

    /** Whether the kind of code a link names is still a kind of code of its book; no kind is always known. */
    static boolean kindKnown(String role, @Nullable String kind, SbpBooks books) {
        if (kind == null) {
            return true;
        }
        Target target = Target.of(role);
        Book book = target == null ? null : books.book(target.bookId());
        return book != null
                && SbpBookNames.kinds(book).stream().anyMatch(col -> col.key().equals(kind));
    }

    /**
     * The columns after a person changed them: a link without its settings gets them by the values of the file.
     * Only a link kept before the choice "when a cell is empty" was there is still guessed required and given a
     * spare column by the program; a link of a newer file loads its empty cells until a person says otherwise.
     */
    public static List<Column> settle(List<Column> columns, Sheet sheet, SbpBooks books) {
        List<Col> cols = columns.stream().map(Col::new).toList();
        SbpColumnLinkGuess.dropLostSpare(cols);
        SbpColumnLinkGuess.guessBy(cols, sheet, books);
        SbpColumnLinkGuess.loadEmpty(cols);
        SbpColumnLinkGuess.guessReq(cols, sheet);
        SbpColumnLinkGuess.guessBackup(cols, sheet, books);
        return cols.stream().map(Col::column).toList();
    }

    static List<Col> working(List<Column> columns) {
        return columns.stream().map(Col::new).toList();
    }

    /** The named columns of the header, and the unnamed ones that hold values: those are not loaded by default. */
    private static List<Col> found(Sheet sheet) {
        int total = sheet.rows() - sheet.first();
        List<Col> cols = new ArrayList<>();
        for (int j = sheet.header.left(); j < sheet.width; j++) {
            String name = j < sheet.names.size() ? sheet.names.get(j) : "";
            int filled = 0;
            List<String> examples = new ArrayList<>();
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                Cell cell = sheet.at(row, j);
                if (cell == null) {
                    continue;
                }
                filled++;
                if (examples.size() < 3 && !examples.contains(cell.text())) {
                    examples.add(cell.text());
                }
            }
            if (name.isEmpty() && filled == 0) {
                continue;
            }
            Col col = new Col(j, name.isEmpty() ? SbpSheet.columnLetters(j) : name);
            col.examples = List.copyOf(examples);
            if (name.isEmpty()) {
                col.hidden = true;
                boolean few = filled < Math.max(1, total * JUNK_SHARE);
                col.junk = new Note(NOTE_NO_NAME, Map.of("filled", filled, "total", total, "few", few ? 1 : 0));
            }
            cols.add(col);
        }
        return cols;
    }

    /**
     * The role by the words of the header. The lowest floor says most: a share is a text, a word of measure is a
     * number or a date, else a book by its name; the floors above give only a measure, never a book.
     */
    static String roleByWords(String name, SbpBooks books) {
        List<String> floors = new ArrayList<>();
        for (String floor : SbpText.floors(name)) {
            String trimmed = SbpText.trim(floor);
            if (!trimmed.isEmpty()) {
                floors.add(trimmed);
            }
        }
        String low = floors.isEmpty() ? name : floors.getLast();
        if (floors.isEmpty() ? ID.matcher(SbpText.lower(low)).find() : anyFloorIsId(floors)) {
            return ROLE_ID;
        }
        String measure = measure(low);
        if (measure != null) {
            return measure;
        }
        Book book = bookByWords(low, books);
        if (book != null) {
            return ROLE_REF + book.id();
        }
        for (int floor = floors.size() - 2; floor >= 0; floor--) {
            String above = measure(floors.get(floor));
            if (above != null) {
                return above;
            }
        }
        return ROLE_TEXT;
    }

    private static boolean anyFloorIsId(List<String> floors) {
        for (String floor : floors) {
            if (ID.matcher(SbpText.lower(floor)).find()) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String measure(String floor) {
        String lower = SbpText.lower(floor);
        if (PERCENT.matcher(lower).find()) {
            return ROLE_TEXT;
        }
        if (MEASURE_NUM.matcher(lower).find()) {
            return ROLE_NUM;
        }
        return MEASURE_DATE.matcher(lower).find() ? ROLE_DATE : null;
    }

    /** The book whose name has the most words in the text; of equals — the one whose word comes first. */
    private static @Nullable Book bookByWords(String text, SbpBooks books) {
        List<String> tokens = SbpText.tokens(text);
        Book best = null;
        int bestScore = 0;
        int bestAt = 0;
        for (Keys keys : books.keys()) {
            int main = 0;
            int extra = 0;
            int at = Integer.MAX_VALUE;
            for (String word : keys.main()) {
                int found = firstMatch(tokens, word);
                if (found >= 0) {
                    main++;
                    at = Math.min(at, found);
                }
            }
            for (String word : keys.extra()) {
                int found = firstMatch(tokens, word);
                if (found >= 0) {
                    extra++;
                    if (at == Integer.MAX_VALUE) {
                        at = found;
                    }
                }
            }
            int need = Math.min(2, keys.main().size());
            boolean fits = (main > 0 && main >= need)
                    || (main >= 1 && extra >= 1)
                    || (keys.main().isEmpty() && extra >= 2);
            if (!fits) {
                continue;
            }
            int score = main * 2 + extra;
            if (best == null || score > bestScore || (score == bestScore && at < bestAt)) {
                best = keys.book();
                bestScore = score;
                bestAt = at;
            }
        }
        return best;
    }

    private static int firstMatch(List<String> tokens, String word) {
        for (int at = 0; at < tokens.size(); at++) {
            if (SbpText.wordMatch(word, tokens.get(at))) {
                return at;
            }
        }
        return -1;
    }

    static @Nullable Book bookOf(Col col, SbpBooks books) {
        Target target = Target.of(col.role);
        return target == null ? null : books.book(target.bookId());
    }
}
