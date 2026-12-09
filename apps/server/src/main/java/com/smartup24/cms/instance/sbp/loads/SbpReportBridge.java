package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRow;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What the reports of module sbp read of the loads: the cells of a loaded row, the search of a value in a reference
 * book, the full name of a row of a book and the rules numbers and names are read by. Reports count by the very
 * rules the loads were checked by, so nothing of them is written a second time; this class only opens them to the
 * package of the reports.
 */
public final class SbpReportBridge {

    private SbpReportBridge() {}

    /** The cells of a row by the loaded columns; null — an empty cell. */
    public static @Nullable Cell[] cells(Row row) {
        return row.cells;
    }

    /** The row of a book a value of a file counts in; null — the book has none. */
    public static @Nullable Hit lookup(SbpBooks books, Book book, String value, By by) {
        return books.lookup(book, value, by);
    }

    /** The same for a value written in a kind of code of the book; {@code kind} is the key of its column. */
    public static @Nullable Hit lookup(SbpBooks books, Book book, String value, By by, @Nullable String kind) {
        return books.lookup(book, value, by, kind);
    }

    /** The row of a book with this code; null — the book has none. */
    public static @Nullable BookRow row(SbpBooks books, Book book, String code) {
        return books.row(book, code);
    }

    /** The name of a row as reports and lists show it: its own, or the one its links give it. */
    public static String fullName(SbpBooks books, Book book, BookRow row) {
        return books.label(book, row);
    }

    /** A cell that holds a number. */
    public static boolean isNum(@Nullable Cell cell) {
        return SbpText.isNum(cell);
    }

    /** The number of a cell {@link #isNum} takes as one. */
    public static double toNum(Cell cell) {
        return SbpText.toNum(cell);
    }

    /** A name without quotes, case and extra spaces. */
    public static String normName(String text) {
        return SbpText.normName(text);
    }

    public static String lower(String text) {
        return SbpText.lower(text);
    }

    public static String trim(String text) {
        return SbpText.trim(text);
    }

    /** The floors of a column name: "top / middle / bottom". */
    public static List<String> floors(String name) {
        return SbpText.floors(name);
    }

    /** A regular expression of the dictionary of the module ({@code column-words.txt}). */
    public static Pattern pattern(String key, boolean anyCase) {
        return SbpText.pattern(key, anyCase);
    }

    /** The lines of a text resource of the module that hold something. */
    public static List<String> resourceLines(String resource) {
        return SbpSheet.resourceLines(resource);
    }

    /** A digest of everything in the books a check goes by: any change of a book gives another one. */
    public static String stamp(SbpBooks books) {
        return SbpLoadCardService.stamp(books);
    }
}
