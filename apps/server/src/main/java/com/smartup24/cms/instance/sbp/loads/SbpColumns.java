package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBooks.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.By;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpBooks.Keys;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.FormulaStat;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Full;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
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
    private static final Pattern ROLE_OF_BOOK = Pattern.compile("ref:(\\d+)(?::(\\d+))?");

    private static final Set<String> PLAIN_ROLES = Set.of(ROLE_NUM, ROLE_DATE, ROLE_ID, ROLE_TEXT);
    private static final char SIGNATURE_COLUMNS = (char) 1;
    private static final char SIGNATURE_NAME = (char) 2;

    private static final double JUNK_SHARE = 0.02;
    private static final double FORMULA_SHARE = 0.5;
    private static final double FREE_TEXT_SHARE = 0.5;
    private static final double FREE_TEXT_FOUND = 0.05;
    private static final int FREE_TEXT_CHARS = 40;
    private static final int FREE_TEXT_WORDS = 3;
    private static final double CODE_KEY_SHARE = 0.5;
    private static final int UNFOUND_MIN = 20;
    private static final double UNFOUND_SHARE = 0.2;
    private static final int NONE_FOUND_MIN = 20;
    private static final double SIBLING_SHARE = 0.9;
    private static final double BACKUP_SHARE = 0.9;

    private SbpColumns() {}

    /**
     * A value the file works out itself.
     *
     * @param kind "sum" — the sum of {@code cols}; "ratio" — {@code a} divided by {@code b}
     * @param pct a ratio shown in percent
     * @param ok in how many rows the numbers agree
     * @param rows in how many rows they were compared
     */
    public record Formula(
            String kind,
            List<String> cols,
            @Nullable String a,
            @Nullable String b,
            boolean pct,
            int ok,
            int rows) {}

    /** Why the program decided so: a reason the screen shows in the reader's language. */
    public record Note(String code, Map<String, Object> args) {}

    /**
     * A link of a file to a reference book through the book of a column: the rows of the file reach the book by the
     * link columns of the books on the way, and the book stands in reports as a field under the name a person gave.
     *
     * @param hops the keys of the link columns walked, from the book of the column of the file on
     * @param bookId the book the way ends at
     * @param roleId the name of the field: a name kept at the book; 0 — the field is named as the book
     */
    public record Link(List<String> hops, long bookId, long roleId) {}

    /**
     * A column of a load.
     *
     * @param index the index of the column on the sheet, from 0
     * @param fileName its name by the header of the file
     * @param name its name in reports: the same until a person changes it
     * @param role "num", "date", "id", "text", "calc", "ref:&lt;book&gt;" or "ref:&lt;book&gt;:&lt;role&gt;"
     * @param hidden not loaded
     * @param formula how the file works the column out; kept after the role is changed, so it can be chosen back
     * @param formulaSheets the sheets the formulas of the column take their numbers from, when that made it a text
     * @param by a link: values are looked for "code" or "name"
     * @param req a link: a row with an empty cell is not loaded
     * @param reqSet a person set {@code req}
     * @param unit a number: 1, 1000 or 1000000 — what one of the file stands for
     * @param fb a link: the letters of the column an empty cell is taken from; empty — none
     * @param fbAuto the program chose {@code fb}
     * @param fbSet a person chose {@code fb}
     * @param kind a link by code: the key of the column of the book that holds the kind of code the values are
     *     written in; null — the own code of the book
     * @param measure a number or a number of a document: the measure a person chose for the column in place of the
     *     one its header names, see {@link SbpMeasures}; null — as the header names it
     * @param links a link: the books further on a person tied the file to through the book of the column, each a
     *     field of reports; null — none
     * @param inReports a text: a person marked the column as a field of reports; null or false — it is not one
     */
    public record Column(
            int index,
            String letters,
            String fileName,
            String name,
            List<String> examples,
            String role,
            boolean hidden,
            @Nullable Formula formula,
            @Nullable Note note,
            List<String> formulaSheets,
            @Nullable String by,
            @Nullable Boolean req,
            boolean reqSet,
            int unit,
            String fb,
            boolean fbAuto,
            boolean fbSet,
            @Nullable Note sibling,
            @Nullable Note junk,
            @Nullable String kind,
            @Nullable String measure,
            @Nullable List<Link> links,
            @Nullable Boolean inReports) {

        /** A column that is no field of reports by itself: a link, a number, a date, or a text nobody marked. */
        public Column(
                int index,
                String letters,
                String fileName,
                String name,
                List<String> examples,
                String role,
                boolean hidden,
                @Nullable Formula formula,
                @Nullable Note note,
                List<String> formulaSheets,
                @Nullable String by,
                @Nullable Boolean req,
                boolean reqSet,
                int unit,
                String fb,
                boolean fbAuto,
                boolean fbSet,
                @Nullable Note sibling,
                @Nullable Note junk,
                @Nullable String kind,
                @Nullable String measure,
                @Nullable List<Link> links) {
            this(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    links,
                    null);
        }

        /** A column that ties the file to no book further than its own. */
        public Column(
                int index,
                String letters,
                String fileName,
                String name,
                List<String> examples,
                String role,
                boolean hidden,
                @Nullable Formula formula,
                @Nullable Note note,
                List<String> formulaSheets,
                @Nullable String by,
                @Nullable Boolean req,
                boolean reqSet,
                int unit,
                String fb,
                boolean fbAuto,
                boolean fbSet,
                @Nullable Note sibling,
                @Nullable Note junk,
                @Nullable String kind,
                @Nullable String measure) {
            this(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    null);
        }

        /** A column whose measure is the one its header names. */
        public Column(
                int index,
                String letters,
                String fileName,
                String name,
                List<String> examples,
                String role,
                boolean hidden,
                @Nullable Formula formula,
                @Nullable Note note,
                List<String> formulaSheets,
                @Nullable String by,
                @Nullable Boolean req,
                boolean reqSet,
                int unit,
                String fb,
                boolean fbAuto,
                boolean fbSet,
                @Nullable Note sibling,
                @Nullable Note junk,
                @Nullable String kind) {
            this(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    null,
                    null);
        }

        /** The column as a person set it, without the values of the file shown as its examples. */
        public Column withoutExamples() {
            return new Column(
                    index,
                    letters,
                    fileName,
                    name,
                    List.of(),
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    links,
                    inReports);
        }

        /** The same column pointing elsewhere: at another book or role, by another kind of code. */
        public Column pointing(String role, @Nullable String kind) {
            return new Column(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    links);
        }

        /** The same column pointing at its book under another name, with other links further on. */
        public Column linked(String role, List<Link> links) {
            return new Column(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    links.isEmpty() ? null : links);
        }

        /** The same text column marked, or not, as a field of reports. */
        public Column reporting(boolean on) {
            return new Column(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    links,
                    on ? Boolean.TRUE : null);
        }

        /** A text column that is loaded and that a person marked as a field of reports. */
        public boolean reported() {
            return !hidden && role.equals(ROLE_TEXT) && Boolean.TRUE.equals(inReports);
        }

        /** The links of the column further on; none for a column that is no link. */
        public List<Link> linksOrNone() {
            return links == null || hidden || !link() ? List.of() : links;
        }

        /** The same column with its measure as the header names it. */
        public Column headerMeasured() {
            return new Column(
                    index,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    null,
                    links);
        }

        public boolean link() {
            return role.startsWith(ROLE_REF);
        }
    }

    /** The book and the role a link column points at; {@code roleId} 0 — the main role. */
    public record Target(long bookId, long roleId) {

        public static @Nullable Target of(String role) {
            Matcher parts = ROLE_OF_BOOK.matcher(role);
            if (!parts.matches()) {
                return null;
            }
            return new Target(
                    Long.parseLong(parts.group(1)), parts.group(2) == null ? 0 : Long.parseLong(parts.group(2)));
        }
    }

    /** A text cell above the header: {@code cell} is its address as Excel names it, "B2". */
    public record Above(String cell, String text) {}

    /** A sheet with merged cells spread over their areas, and its header. */
    public static final class Sheet {

        final @Nullable Cell[][] cells;
        final int width;
        final Header header;
        final List<String> names;
        final Map<Integer, FormulaStat> formulas;
        final List<Above> above;

        private Sheet(
                @Nullable Cell[][] cells,
                int width,
                Header header,
                List<String> names,
                Map<Integer, FormulaStat> f,
                List<Above> above) {
            this.cells = cells;
            this.width = width;
            this.header = header;
            this.names = names;
            this.formulas = f;
            this.above = above;
        }

        /** The texts of the cells above the header, as the sheet has them before merged cells are spread. */
        public List<Above> above() {
            return above;
        }

        public static Sheet of(Full full, Header header) {
            List<List<@Nullable Cell>> rows = full.rows();
            int width = SbpSheet.width(rows);
            Cell[][] cells = new Cell[rows.size()][width];
            for (int row = 0; row < rows.size(); row++) {
                List<@Nullable Cell> source = rows.get(row);
                for (int column = 0; column < source.size(); column++) {
                    cells[row][column] = source.get(column);
                }
            }
            for (Merge merge : full.merges()) {
                Cell value = SbpSheet.at(rows, merge.firstRow(), merge.firstColumn());
                if (value == null) {
                    continue;
                }
                for (int row = merge.firstRow(); row <= Math.min(merge.lastRow(), rows.size() - 1); row++) {
                    for (int column = merge.firstColumn();
                            column <= Math.min(merge.lastColumn(), width - 1);
                            column++) {
                        if (cells[row][column] == null) {
                            cells[row][column] = value;
                        }
                    }
                }
            }
            List<List<@Nullable Cell>> head =
                    rows.subList(0, Math.min(rows.size(), com.smartup24.cms.instance.sbp.SbpPref.HEADER_WINDOW_ROWS));
            List<Above> above = new ArrayList<>();
            for (int row = 0; row < Math.min(header.top(), rows.size()); row++) {
                List<@Nullable Cell> source = rows.get(row);
                for (int column = 0; column < source.size(); column++) {
                    Cell cell = source.get(column);
                    if (cell != null && !cell.number() && !SbpText.blank(cell.text())) {
                        above.add(new Above(SbpSheet.columnLetters(column) + (row + 1), cell.text()));
                    }
                }
            }
            return new Sheet(
                    cells,
                    width,
                    header,
                    SbpHeaderGuess.names(head, full.merges(), header),
                    full.formulas(),
                    List.copyOf(above));
        }

        /** The first row under the header. */
        int first() {
            return header.bottom() + 1;
        }

        int rows() {
            return cells.length;
        }

        @Nullable
        Cell at(int row, int column) {
            return cells[row][column];
        }

        boolean rowHolds(int row) {
            for (Cell cell : cells[row]) {
                if (cell != null) {
                    return true;
                }
            }
            return false;
        }

        /** The rows under the header that hold anything, in any column of the sheet. */
        List<Integer> dataRows() {
            List<Integer> rows = new ArrayList<>();
            for (int row = first(); row < rows(); row++) {
                if (rowHolds(row)) {
                    rows.add(row);
                }
            }
            return rows;
        }
    }

    /** A column while the rules work on it. */
    static final class Col {
        final int j;
        final String letters;
        final String fileName;
        String name;
        List<String> examples;
        String role = ROLE_TEXT;
        boolean hidden;

        @Nullable
        Formula formula;

        @Nullable
        Note note;

        List<String> formulaSheets = List.of();

        @Nullable
        String by;

        @Nullable
        Boolean req;

        boolean reqSet;
        int unit = 1;
        String fb = "";
        boolean fbAuto;
        boolean fbSet;

        @Nullable
        Note sibling;

        @Nullable
        Note junk;

        @Nullable
        String kind;

        @Nullable
        String measure;

        @Nullable
        List<Link> links;

        @Nullable
        Boolean inReports;

        Col(int j, String fileName) {
            this.j = j;
            this.letters = SbpSheet.columnLetters(j);
            this.fileName = fileName;
            this.name = fileName;
            this.examples = List.of();
        }

        Col(Column stored) {
            this(stored.index(), stored.fileName());
            name = stored.name();
            examples = stored.examples();
            role = stored.role();
            hidden = stored.hidden();
            formula = stored.formula();
            note = stored.note();
            formulaSheets = stored.formulaSheets();
            by = stored.by();
            req = stored.req();
            reqSet = stored.reqSet();
            unit = stored.unit();
            fb = stored.fb();
            fbAuto = stored.fbAuto();
            fbSet = stored.fbSet();
            sibling = stored.sibling();
            junk = stored.junk();
            kind = stored.kind();
            measure = stored.measure();
            links = stored.links();
            inReports = stored.inReports();
        }

        boolean link() {
            return role.startsWith(ROLE_REF);
        }

        Column column() {
            return new Column(
                    j,
                    letters,
                    fileName,
                    name,
                    examples,
                    role,
                    hidden,
                    formula,
                    note,
                    formulaSheets,
                    by,
                    req,
                    reqSet,
                    unit,
                    fb,
                    fbAuto,
                    fbSet,
                    sibling,
                    junk,
                    kind,
                    measure,
                    link() ? links : null,
                    role.equals(ROLE_TEXT) && Boolean.TRUE.equals(inReports) ? Boolean.TRUE : null);
        }
    }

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
            demoteFreeText(cols, sheet, books);
            SbpCalc.detect(cols, sheet);
            demoteFormulas(cols, sheet);
        }
        guessBy(cols, sheet, books);
        if (!remembered) {
            guessSibling(cols, sheet, books);
            demoteNameWhenCode(cols, sheet, books);
            demoteUnfound(cols, sheet, books);
        }
        guessReq(cols, sheet);
        if (!remembered) {
            guessBackup(cols, sheet, books);
        }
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
            for (SbpBooks.BookRole known : member.roles()) {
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
            col.req = kept.reqSet() ? kept.req() : null;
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
                && SbpBooks.kinds(book).stream().anyMatch(col -> col.key().equals(kind));
    }

    /**
     * The columns after a person changed them: a link without its settings gets them by the values of the file.
     */
    public static List<Column> settle(List<Column> columns, Sheet sheet, SbpBooks books) {
        List<Col> cols = columns.stream().map(Col::new).toList();
        guessBy(cols, sheet, books);
        guessReq(cols, sheet);
        guessBackup(cols, sheet, books);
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

    private static boolean freeText(String value) {
        return value.length() > FREE_TEXT_CHARS || SbpText.spaceSplit(value).length > FREE_TEXT_WORDS;
    }

    /**
     * A link guessed by the header, while the column holds free text: half of the values and more are long, and
     * less than a twentieth of the different values is in the book — the column is a text by default.
     */
    private static void demoteFreeText(List<Col> cols, Sheet sheet, SbpBooks books) {
        for (Col col : cols) {
            Book book = bookOf(col, books);
            if (book == null) {
                continue;
            }
            int values = 0;
            int free = 0;
            Set<String> distinct = new LinkedHashSet<>();
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                Cell cell = sheet.at(row, col.j);
                if (cell == null) {
                    continue;
                }
                values++;
                if (freeText(cell.text())) {
                    free++;
                }
                distinct.add(cell.text());
            }
            if (values == 0 || free < values * FREE_TEXT_SHARE) {
                continue;
            }
            int found = 0;
            for (String value : distinct) {
                if (books.lookup(book, value, By.ANY) != null) {
                    found++;
                }
            }
            if (found >= distinct.size() * FREE_TEXT_FOUND) {
                continue;
            }
            col.role = ROLE_TEXT;
            col.note = new Note(
                    NOTE_FREE_TEXT,
                    Map.of(
                            "pct", Math.round(100.0 * free / values),
                            "book", book.name(),
                            "found", found,
                            "total", distinct.size()));
        }
    }

    /**
     * A number column where half of the filled cells and more are formulas on another sheet: a text by default —
     * its numbers are loaded from that sheet already.
     */
    private static void demoteFormulas(List<Col> cols, Sheet sheet) {
        for (Col col : cols) {
            FormulaStat stat = sheet.formulas.get(col.j);
            if (!col.role.equals(ROLE_NUM) || stat == null || stat.other() == 0) {
                continue;
            }
            int filled = 0;
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                if (sheet.at(row, col.j) != null) {
                    filled++;
                }
            }
            if (stat.other() < filled * FORMULA_SHARE) {
                continue;
            }
            col.role = ROLE_TEXT;
            col.formulaSheets = stat.sheets();
        }
    }

    /**
     * By code or by name: by what more of the different values of the column are found in the book. A book with
     * several kinds of code is tried by each: the kind more values are found by than by the own code and by name
     * is the kind the column is written in.
     */
    private static void guessBy(List<Col> cols, Sheet sheet, SbpBooks books) {
        for (Col col : cols) {
            if (!col.link() || col.by != null) {
                continue;
            }
            col.kind = null;
            Book book = bookOf(col, books);
            if (book == null) {
                col.by = BY_CODE;
                continue;
            }
            List<BookCol> kinds = SbpBooks.kinds(book);
            int[] byKind = new int[kinds.size()];
            Set<String> seen = new HashSet<>();
            int byCode = 0;
            int byName = 0;
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                Cell cell = sheet.at(row, col.j);
                if (cell == null || !seen.add(cell.text())) {
                    continue;
                }
                for (int kind = 0; kind < byKind.length; kind++) {
                    if (books.lookup(book, cell.text(), By.CODE, kinds.get(kind).key()) != null) {
                        byKind[kind]++;
                    }
                }
                Hit code = books.lookup(book, cell.text(), By.CODE);
                Hit name = books.lookup(book, cell.text(), By.NAME);
                // A value that is both the code and the name of one row votes for neither.
                if (code != null && name != null && code.code().equals(name.code())) {
                    continue;
                }
                if (code != null) {
                    byCode++;
                } else if (name != null) {
                    byName++;
                }
            }
            col.by = byName > byCode ? BY_NAME : BY_CODE;
            int most = Math.max(byCode, byName);
            for (int kind = 0; kind < byKind.length; kind++) {
                if (byKind[kind] > most) {
                    most = byKind[kind];
                    col.kind = kinds.get(kind).key();
                    col.by = BY_CODE;
                }
            }
        }
    }

    /**
     * None of 20 and more values is in the guessed book, while nine tenths of them are in its sibling: the sibling
     * is taken.
     */
    private static void guessSibling(List<Col> cols, Sheet sheet, SbpBooks books) {
        List<Integer> rows = sheet.dataRows();
        for (Col col : cols) {
            Book book = col.hidden ? null : bookOf(col, books);
            if (book == null) {
                continue;
            }
            List<String> values = new ArrayList<>();
            for (int row : rows) {
                Cell cell = sheet.at(row, col.j);
                if (cell != null) {
                    values.add(cell.text());
                }
            }
            if (values.size() < NONE_FOUND_MIN) {
                continue;
            }
            By by = BY_NAME.equals(col.by) ? By.NAME : By.CODE;
            String kind = col.kind;
            if (values.stream().anyMatch(value -> books.lookup(book, value, by, kind) != null)) {
                continue;
            }
            Book best = null;
            int bestFound = 0;
            for (Book sibling : books.siblings(book)) {
                int found = 0;
                for (String value : values) {
                    if (books.lookup(sibling, value, By.CODE) != null) {
                        found++;
                    }
                }
                if (found >= values.size() * SIBLING_SHARE && (best == null || found > bestFound)) {
                    best = sibling;
                    bestFound = found;
                }
            }
            if (best == null) {
                continue;
            }
            col.role = ROLE_REF + best.id();
            col.by = null;
            col.kind = null;
            col.req = null;
            col.sibling =
                    new Note(NOTE_SIBLING, Map.of("found", bestFound, "total", values.size(), "book", book.name()));
            guessBy(List.of(col), sheet, books);
        }
    }

    private record Found(int total, int byCode, int byName) {

        boolean codeKey() {
            return byCode >= Math.max(1, total * CODE_KEY_SHARE);
        }
    }

    /**
     * The code matters more than the name: when the file has a column with the codes of a book — or of a book one
     * or two links away from it — another column that points at the book by name is a text by default.
     */
    private static void demoteNameWhenCode(List<Col> cols, Sheet sheet, SbpBooks books) {
        List<Integer> rows = sheet.dataRows();
        List<Col> links = cols.stream().filter(col -> !col.hidden && col.link()).toList();
        Map<Col, Found> found = new HashMap<>();
        for (Col col : links) {
            Book book = bookOf(col, books);
            if (book == null) {
                continue;
            }
            Set<String> distinct = new LinkedHashSet<>();
            for (int row : rows) {
                Cell cell = sheet.at(row, col.j);
                if (cell != null) {
                    distinct.add(cell.text());
                }
            }
            if (distinct.isEmpty()) {
                continue;
            }
            int byCode = 0;
            int byName = 0;
            for (String value : distinct) {
                if (books.lookup(book, value, By.CODE, col.kind) != null) {
                    byCode++;
                } else if (books.lookup(book, value, By.NAME) != null) {
                    byName++;
                }
            }
            found.put(col, new Found(distinct.size(), byCode, byName));
        }
        for (Col col : links) {
            Found mine = found.get(col);
            Book book = bookOf(col, books);
            if (mine == null
                    || book == null
                    || mine.codeKey()
                    || (mine.byCode() > 0 && mine.byCode() >= mine.byName())) {
                continue;
            }
            Col key = null;
            for (Col other : links) {
                Found theirs = found.get(other);
                Book otherBook = bookOf(other, books);
                if (other == col || theirs == null || !theirs.codeKey() || otherBook == null) {
                    continue;
                }
                if (other.role.equals(col.role) || books.linkedFrom(otherBook).contains(book.id())) {
                    key = other;
                    break;
                }
            }
            Book keyBook = key == null ? null : bookOf(key, books);
            if (key == null || keyBook == null) {
                continue;
            }
            Map<String, Object> args = new HashMap<>();
            args.put("book", book.name());
            args.put("keyLetters", key.letters);
            args.put("keyName", key.name);
            args.put("keyBook", keyBook.id() == book.id() ? "" : keyBook.name());
            col.role = ROLE_TEXT;
            col.by = null;
            col.kind = null;
            col.req = null;
            col.sibling = null;
            if (col.fbAuto) {
                col.fb = "";
                col.fbAuto = false;
            }
            col.note = new Note(NOTE_KEY_EXISTS, Map.copyOf(args));
        }
    }

    /**
     * A link guessed by the header, while of 20 and more different values less than a fifth is in the book: a text
     * by default, or nearly every row of the file would be turned down for one wrong guess.
     */
    private static void demoteUnfound(List<Col> cols, Sheet sheet, SbpBooks books) {
        for (Col col : cols) {
            Book book = col.hidden ? null : bookOf(col, books);
            if (book == null) {
                continue;
            }
            Set<String> distinct = new LinkedHashSet<>();
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                Cell cell = sheet.at(row, col.j);
                if (cell != null) {
                    distinct.add(cell.text());
                }
            }
            if (distinct.size() < UNFOUND_MIN) {
                continue;
            }
            int found = 0;
            for (String value : distinct) {
                if (books.lookup(book, value, By.ANY) != null) {
                    found++;
                }
            }
            if (found >= distinct.size() * UNFOUND_SHARE) {
                continue;
            }
            col.role = ROLE_TEXT;
            col.by = null;
            col.kind = null;
            col.fb = "";
            col.fbAuto = false;
            col.sibling = null;
            col.note = new Note(NOTE_UNFOUND, Map.of("book", book.name(), "found", found, "total", distinct.size()));
        }
    }

    /**
     * A row with an empty cell of a required link is not loaded. Required by default are the first link — the key
     * of the row — and the links that have no empty cell in the file.
     */
    private static void guessReq(List<Col> cols, Sheet sheet) {
        boolean first = true;
        for (Col col : cols) {
            if (col.hidden || !col.link()) {
                continue;
            }
            if (col.req == null) {
                col.req = first || noEmptyCell(sheet, col.j);
            }
            first = false;
        }
    }

    private static boolean noEmptyCell(Sheet sheet, int column) {
        for (int row = sheet.first(); row < sheet.rows(); row++) {
            if (sheet.at(row, column) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * For a link with empty cells: the column an empty cell is taken from. It is a link to a book tied to the book
     * of the key, and its values in the rows with an empty key are found in the book of the key in nine cases of
     * ten — with at least one found for a reason stronger than a code that happens to be the same.
     */
    private static void guessBackup(List<Col> cols, Sheet sheet, SbpBooks books) {
        List<Integer> rows = sheet.dataRows();
        List<Col> links = cols.stream().filter(col -> !col.hidden && col.link()).toList();
        for (Col key : links) {
            Book keyBook = bookOf(key, books);
            if (!key.fb.isEmpty() || key.fbSet || keyBook == null) {
                continue;
            }
            List<Integer> empty =
                    rows.stream().filter(row -> sheet.at(row, key.j) == null).toList();
            if (empty.isEmpty()) {
                continue;
            }
            Col best = null;
            int bestFound = 0;
            int bestStrong = 0;
            for (Col other : links) {
                Book otherBook = other == key ? null : bookOf(other, books);
                if (otherBook == null || otherBook.id() == keyBook.id()) {
                    continue;
                }
                BookCol forward = SbpBooks.link(keyBook, otherBook);
                BookCol back = SbpBooks.link(otherBook, keyBook);
                if (forward == null && back == null) {
                    continue;
                }
                int found = 0;
                int strong = 0;
                for (int row : empty) {
                    Cell cell = sheet.at(row, other.j);
                    Hit hit = cell == null ? null : books.lookup(keyBook, cell.text(), By.CODES);
                    if (cell == null || hit == null) {
                        continue;
                    }
                    String value = cell.text();
                    found++;
                    if (hit.alt()
                            || !hit.code().equals(value)
                            || (forward != null && value.equals(books.value(keyBook, hit.code(), forward.key())))
                            || (back != null && hit.code().equals(books.value(otherBook, value, back.key())))) {
                        strong++;
                    }
                }
                boolean better = best == null || strong > bestStrong || (strong == bestStrong && found > bestFound);
                if (strong > 0 && found >= empty.size() * BACKUP_SHARE && better) {
                    best = other;
                    bestFound = found;
                    bestStrong = strong;
                }
            }
            if (best != null) {
                key.fb = best.letters;
                key.fbAuto = true;
            }
        }
    }
}
