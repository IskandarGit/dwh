package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.FormulaStat;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Full;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import org.jspecify.annotations.Nullable;

/** What the guess of the columns of a sheet works with: the sheet, its columns as read, and the small parts of a column. */
public final class SbpColumnShapes {

    private SbpColumnShapes() {}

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

    /** The book and the role a link column points at; {@code roleId} 0 — the main role. */
    public record Target(long bookId, long roleId) {

        public static @Nullable Target of(String role) {
            Matcher parts = SbpColumns.ROLE_OF_BOOK.matcher(role);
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
        String role = SbpColumns.ROLE_TEXT;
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

        /** What becomes of a row with an empty cell of the link; null — nobody chose yet. */
        @Nullable
        String empty;

        /** The field of the book the value of the spare column is looked for by; null — by any. */
        @Nullable
        String fbBy;

        /**
         * A link kept before the choice "when a cell is empty" was there: the program still guesses whether it is
         * required and which column is its spare one, as it did when the column was kept.
         */
        boolean legacy;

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
            empty = stored.empty();
            fbBy = stored.fbBy();
            legacy = stored.link() && stored.empty() == null;
        }

        boolean link() {
            return role.startsWith(SbpColumns.ROLE_REF);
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
                    role.equals(SbpColumns.ROLE_TEXT) && Boolean.TRUE.equals(inReports) ? Boolean.TRUE : null,
                    link() ? empty : null,
                    link() ? fbBy : null);
        }
    }
}
