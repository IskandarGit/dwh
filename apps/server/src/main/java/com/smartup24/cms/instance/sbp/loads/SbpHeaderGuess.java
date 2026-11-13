package com.smartup24.cms.instance.sbp.loads;

import static com.smartup24.cms.instance.sbp.loads.SbpSheet.at;

import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Merge;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Where the header of a sheet is and what its columns are called. The rules are general, the same for every file:
 * nothing here knows a file, a sheet or a department.
 *
 * <p>The place of a header is its first cell (row {@code top}, column {@code left}) and its last row {@code bottom};
 * the rows above and the columns to the left do not go into the load.
 */
public final class SbpHeaderGuess {

    private static final Pattern OF_WHICH = ofWhich();

    private SbpHeaderGuess() {}

    /**
     * Looks for the header. The anchor row is the one with the most words among the rows without numbers (the rows
     * of data hold numbers). Upwards go the neighbour rows without numbers that hold at least three cells and, merged
     * areas counted, cover at least half of the columns with data (a title of the sheet or a date stamp holds one or
     * two cells); a row covered by a merged area from above, and a row where a merged area going down starts, are
     * header rows too. Downwards go the neighbour rows without numbers that hold at least two cells or are covered
     * from above. The first column is the first one that holds anything from the header down. A number or a date
     * written as text is data, not a header.
     *
     * @return null when no row of the sheet holds a word
     */
    public static @Nullable Header guess(List<List<@Nullable Cell>> rows, List<Merge> merges) {
        int best = anchor(rows, true);
        if (best < 0) {
            best = anchor(rows, false);
        }
        if (best < 0) {
            return null;
        }
        int size = rows.size();
        int columns = SbpSheet.width(rows);
        boolean[][] covered = new boolean[size][columns];
        for (int row = 0; row < size; row++) {
            for (int column = 0; column < columns; column++) {
                covered[row][column] = at(rows, row, column) != null;
            }
        }
        boolean[] fromAbove = new boolean[size];
        boolean[] startsDown = new boolean[size];
        for (Merge merge : merges) {
            if (at(rows, merge.firstRow(), merge.firstColumn()) == null) {
                continue;
            }
            if (merge.lastRow() > merge.firstRow()) {
                startsDown[merge.firstRow()] = true;
            }
            for (int row = merge.firstRow(); row <= Math.min(merge.lastRow(), size - 1); row++) {
                for (int column = merge.firstColumn(); column <= Math.min(merge.lastColumn(), columns - 1); column++) {
                    covered[row][column] = true;
                }
                if (row > merge.firstRow()) {
                    fromAbove[row] = true;
                }
            }
        }
        int width = Math.max(1, dataColumns(rows, best));

        IntPredicate noNumbers = row -> row >= 0 && row < size && allCells(rows.get(row), Cell::word);
        IntPredicate noNumericCells = row -> row >= 0 && row < size && allCells(rows.get(row), cell -> !cell.number());

        int top = best;
        while (top - 1 >= 0
                && ((noNumericCells.test(top - 1) && (fromAbove[top - 1] || startsDown[top - 1]))
                        || (noNumbers.test(top - 1)
                                && own(rows.get(top - 1)) >= 3
                                && coverage(covered[top - 1], width) >= 0.5))) {
            top--;
        }
        int bottom = best;
        while (bottom - top + 1 < SbpPref.HEADER_MAX_ROWS
                && bottom + 1 < size
                && ((noNumericCells.test(bottom + 1) && fromAbove[bottom + 1])
                        || (noNumbers.test(bottom + 1) && own(rows.get(bottom + 1)) >= 2))) {
            bottom++;
        }
        int left = 0;
        while (left < columns - 1 && !filledFrom(rows, top, left)) {
            left++;
        }
        return new Header(top, bottom, left);
    }

    /**
     * The names of the columns by the header, by column index; an empty text — the column has no name.
     *
     * <ol>
     *   <li>the text of a cell with white space collapsed; the text of a merged cell holds for its whole area;
     *   <li>a column has a name when some row of the header holds a text in it (before anything is inherited);
     *   <li>a cell that starts with "of which" takes the text of its neighbour on the left in front;
     *   <li>in a header of two rows or more an empty cell takes the text on its left: in the top row always, in the
     *       rows below only when every floor above is the same for it and for its neighbour;
     *   <li>the name is the floors from top to bottom joined with " / ", a floor repeated in a row taken once.
     * </ol>
     */
    public static List<String> names(List<List<@Nullable Cell>> rows, List<Merge> merges, Header header) {
        int columns = SbpSheet.width(rows);
        int top = header.top();
        int left = header.left();
        int height = header.bottom() - top + 1;
        @Nullable String[][] text = new String[height][columns];
        for (int floor = 0; floor < height; floor++) {
            for (int column = left; column < columns; column++) {
                Cell cell = at(rows, top + floor, column);
                text[floor][column] = cell == null ? null : SbpSheet.clean(cell.text());
            }
        }
        for (Merge merge : merges) {
            Cell cell = at(rows, merge.firstRow(), merge.firstColumn());
            if (cell == null) {
                continue;
            }
            String merged = SbpSheet.clean(cell.text());
            for (int row = Math.max(merge.firstRow(), top); row <= Math.min(merge.lastRow(), header.bottom()); row++) {
                for (int column = Math.max(merge.firstColumn(), left);
                        column <= Math.min(merge.lastColumn(), columns - 1);
                        column++) {
                    text[row - top][column] = merged;
                }
            }
        }
        boolean[] own = new boolean[columns];
        for (int column = left; column < columns; column++) {
            for (int floor = 0; floor < height; floor++) {
                own[column] |= text[floor][column] != null;
            }
        }
        for (int floor = 0; floor < height; floor++) {
            joinOfWhich(text[floor], left);
        }
        if (height >= 2) {
            for (int floor = 0; floor < height; floor++) {
                inheritFromLeft(text, floor, left);
            }
        }
        List<String> names = new ArrayList<>(columns);
        for (int column = 0; column < columns; column++) {
            names.add(column < left || !own[column] ? "" : name(text, column));
        }
        return names;
    }

    /** The row with the most words; with {@code wordsOnly} — among the rows that hold nothing but words. */
    private static int anchor(List<List<@Nullable Cell>> rows, boolean wordsOnly) {
        int best = -1;
        long bestWords = 0;
        for (int row = 0; row < rows.size(); row++) {
            List<@Nullable Cell> cells = rows.get(row);
            if (wordsOnly && !allCells(cells, Cell::word)) {
                continue;
            }
            long words =
                    cells.stream().filter(cell -> cell != null && cell.word()).count();
            if (words > bestWords) {
                bestWords = words;
                best = row;
            }
        }
        return best;
    }

    private static boolean allCells(List<@Nullable Cell> cells, java.util.function.Predicate<Cell> rule) {
        for (Cell cell : cells) {
            if (cell != null && !rule.test(cell)) {
                return false;
            }
        }
        return true;
    }

    private static int own(List<@Nullable Cell> cells) {
        return (int) cells.stream().filter(Objects::nonNull).count();
    }

    private static double coverage(boolean[] covered, int width) {
        int count = 0;
        for (boolean one : covered) {
            if (one) {
                count++;
            }
        }
        return (double) count / width;
    }

    /** How many columns hold anything under the anchor row. */
    private static int dataColumns(List<List<@Nullable Cell>> rows, int anchor) {
        Set<Integer> columns = new HashSet<>();
        for (int row = anchor + 1; row < rows.size(); row++) {
            List<@Nullable Cell> cells = rows.get(row);
            for (int column = 0; column < cells.size(); column++) {
                if (cells.get(column) != null) {
                    columns.add(column);
                }
            }
        }
        return columns.size();
    }

    private static boolean filledFrom(List<List<@Nullable Cell>> rows, int top, int column) {
        for (int row = top; row < rows.size(); row++) {
            if (at(rows, row, column) != null) {
                return true;
            }
        }
        return false;
    }

    private static void joinOfWhich(@Nullable String[] floor, int left) {
        @Nullable String[] original = floor.clone();
        for (int column = left + 1; column < floor.length; column++) {
            String own = original[column];
            if (own == null || !ofWhich(own)) {
                continue;
            }
            int neighbour = column - 1;
            while (neighbour >= left && (original[neighbour] == null || ofWhich(original[neighbour]))) {
                neighbour--;
            }
            if (neighbour >= left) {
                floor[column] = original[neighbour] + " / " + own;
            }
        }
    }

    private static void inheritFromLeft(@Nullable String[][] text, int floor, int left) {
        for (int column = left + 1; column < text[floor].length; column++) {
            if (text[floor][column] != null) {
                continue;
            }
            boolean same = true;
            for (int above = 0; above < floor && same; above++) {
                same = Objects.equals(text[above][column], text[above][column - 1]);
            }
            if (same) {
                text[floor][column] = text[floor][column - 1];
            }
        }
    }

    private static String name(@Nullable String[][] text, int column) {
        List<String> parts = new ArrayList<>();
        for (@Nullable String[] floor : text) {
            String part = floor[column];
            if (part != null && (parts.isEmpty() || !parts.getLast().equals(part))) {
                parts.add(part);
            }
        }
        return String.join(" / ", parts);
    }

    private static boolean ofWhich(String text) {
        return OF_WHICH.matcher(text.toLowerCase(Locale.ROOT)).find();
    }

    private static Pattern ofWhich() {
        String words = SbpSheet.resourceLines("/sbp/of-which-words.txt").stream()
                .map(word -> Pattern.quote(word.toLowerCase(Locale.ROOT)))
                .collect(Collectors.joining("|"));
        return Pattern.compile("^(" + words + ")(?!\\p{L})");
    }
}
