package com.smartup24.cms.instance.sbp.loads;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** The pieces a sheet of a data file is described with: a cell, a merged area, the place of the header. */
public final class SbpSheet {

    private static final Pattern SPACES = Pattern.compile("\\s+");

    /** What JavaScript's Number() takes as a decimal number: the rule of the prototype the guess was tuned on. */
    private static final Pattern NUMBER =
            Pattern.compile("[+-]?(\\d+\\.?\\d*([eE][+-]?\\d+)?|\\.\\d+([eE][+-]?\\d+)?)");

    private static final Pattern DATE_START = Pattern.compile("^(\\d{2}\\.\\d{2}\\.\\d{4}|\\d{4}-\\d{2}-\\d{2})");

    private SbpSheet() {}

    /**
     * A cell that holds something.
     *
     * @param text the value as a person sees it
     * @param number the cell is numeric in the file (a number or a date), not a text
     */
    public record Cell(String text, boolean number) {

        /** A text that is neither a number nor a date written as text: a word of a header, not a value of a row. */
        public boolean word() {
            return !number && !numberText(text) && !dateText(text);
        }
    }

    /** A merged area of a sheet; rows and columns from 0. */
    public record Merge(int firstRow, int firstColumn, int lastRow, int lastColumn) {}

    /** The place of a header: its first and last row and its first column, all from 0. */
    public record Header(int top, int bottom, int left) {}

    /** The cell of a row, or null when the row is shorter or the cell is empty. */
    public static @Nullable Cell at(List<List<@Nullable Cell>> rows, int row, int column) {
        if (row < 0 || row >= rows.size()) {
            return null;
        }
        List<@Nullable Cell> cells = rows.get(row);
        return column >= 0 && column < cells.size() ? cells.get(column) : null;
    }

    /** The widest row of the sheet. */
    public static int width(List<List<@Nullable Cell>> rows) {
        int width = 0;
        for (List<@Nullable Cell> row : rows) {
            width = Math.max(width, row.size());
        }
        return width;
    }

    /** "1 234,5" and "12.5" are numbers written as text. */
    static boolean numberText(String text) {
        String compact = SPACES.matcher(text).replaceAll("").replaceFirst(",", ".");
        return !compact.isEmpty() && NUMBER.matcher(compact).matches();
    }

    /** "01.05.2026 ..." and "2026-05-01 ..." are dates written as text. */
    static boolean dateText(String text) {
        return DATE_START.matcher(text.strip()).find();
    }

    /** White space and line breaks of a header cell collapse to one space. */
    static String clean(String text) {
        return SPACES.matcher(text).replaceAll(" ").strip();
    }

    /** The letters of a column as Excel shows them: 0 is A, 26 is AA. */
    public static String columnLetters(int index) {
        StringBuilder letters = new StringBuilder();
        int rest = index + 1;
        while (rest > 0) {
            int digit = (rest - 1) % 26;
            letters.insert(0, (char) ('A' + digit));
            rest = (rest - digit - 1) / 26;
        }
        return letters.toString();
    }

    /** The index of a column by its letters: A is 0. */
    static int columnIndex(String letters) {
        int index = 0;
        for (int at = 0; at < letters.length(); at++) {
            index = index * 26 + (letters.charAt(at) - 'A' + 1);
        }
        return index - 1;
    }

    /** The lines of a text resource of the module that hold something; a line that starts with # is a comment. */
    static List<String> resourceLines(String resource) {
        try (InputStream content = SbpSheet.class.getResourceAsStream(resource)) {
            if (content == null) {
                throw new IllegalStateException("The resource " + resource + " is missing");
            }
            List<String> lines = new ArrayList<>();
            for (String line : new String(content.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .toList()) {
                String text = line.strip();
                if (!text.isEmpty() && !text.startsWith("#")) {
                    lines.add(text);
                }
            }
            return List.copyOf(lines);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The resource " + resource + " cannot be read", unreadable);
        }
    }
}
