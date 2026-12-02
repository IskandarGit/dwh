package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpColumnLinkGuess.Found;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Note;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.FormulaStat;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Second thoughts of the guess: a column taken for a link or a number that its values show to be a text. */
public final class SbpColumnDemotions {

    private SbpColumnDemotions() {}

    static boolean freeText(String value) {
        return value.length() > SbpColumns.FREE_TEXT_CHARS
                || SbpText.spaceSplit(value).length > SbpColumns.FREE_TEXT_WORDS;
    }

    /**
     * A link guessed by the header, while the column holds free text: half of the values and more are long, and
     * less than a twentieth of the different values is in the book — the column is a text by default.
     */
    static void demoteFreeText(List<Col> cols, Sheet sheet, SbpBooks books) {
        for (Col col : cols) {
            Book book = SbpColumns.bookOf(col, books);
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
            if (values == 0 || free < values * SbpColumns.FREE_TEXT_SHARE) {
                continue;
            }
            int found = 0;
            for (String value : distinct) {
                if (books.lookup(book, value, By.ANY) != null) {
                    found++;
                }
            }
            if (found >= distinct.size() * SbpColumns.FREE_TEXT_FOUND) {
                continue;
            }
            col.role = SbpColumns.ROLE_TEXT;
            col.note = new Note(
                    SbpColumns.NOTE_FREE_TEXT,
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
    static void demoteFormulas(List<Col> cols, Sheet sheet) {
        for (Col col : cols) {
            FormulaStat stat = sheet.formulas.get(col.j);
            if (!col.role.equals(SbpColumns.ROLE_NUM) || stat == null || stat.other() == 0) {
                continue;
            }
            int filled = 0;
            for (int row = sheet.first(); row < sheet.rows(); row++) {
                if (sheet.at(row, col.j) != null) {
                    filled++;
                }
            }
            if (stat.other() < filled * SbpColumns.FORMULA_SHARE) {
                continue;
            }
            col.role = SbpColumns.ROLE_TEXT;
            col.formulaSheets = stat.sheets();
        }
    }

    /**
     * The code matters more than the name: when the file has a column with the codes of a book — or of a book one
     * or two links away from it — another column that points at the book by name is a text by default.
     */
    static void demoteNameWhenCode(List<Col> cols, Sheet sheet, SbpBooks books) {
        List<Col> links = cols.stream().filter(col -> !col.hidden && col.link()).toList();
        Map<Col, Found> found = foundByCodeAndName(links, sheet, books);
        for (Col col : links) {
            Found mine = found.get(col);
            Book book = SbpColumns.bookOf(col, books);
            if (mine == null
                    || book == null
                    || mine.codeKey()
                    || (mine.byCode() > 0 && mine.byCode() >= mine.byName())) {
                continue;
            }
            Col key = codeColumnFor(col, book, links, found, books);
            Book keyBook = key == null ? null : SbpColumns.bookOf(key, books);
            if (key == null || keyBook == null) {
                continue;
            }
            Map<String, Object> args = new HashMap<>();
            args.put("book", book.name());
            args.put("keyLetters", key.letters);
            args.put("keyName", key.name);
            args.put("keyBook", keyBook.id() == book.id() ? "" : keyBook.name());
            col.role = SbpColumns.ROLE_TEXT;
            col.by = null;
            col.kind = null;
            col.req = null;
            col.sibling = null;
            if (col.fbAuto) {
                col.fb = "";
                col.fbAuto = false;
            }
            col.note = new Note(SbpColumns.NOTE_KEY_EXISTS, Map.copyOf(args));
        }
    }

    /** How many of the different values of every link column are found in its book by code and by name. */
    private static Map<Col, Found> foundByCodeAndName(List<Col> links, Sheet sheet, SbpBooks books) {
        List<Integer> rows = sheet.dataRows();
        Map<Col, Found> found = new HashMap<>();
        for (Col col : links) {
            Book book = SbpColumns.bookOf(col, books);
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
        return found;
    }

    /** The first other column that holds the codes of the book of the column, or of a book linked to it. */
    private static @Nullable Col codeColumnFor(
            Col col, Book book, List<Col> links, Map<Col, Found> found, SbpBooks books) {
        for (Col other : links) {
            Found theirs = found.get(other);
            Book otherBook = SbpColumns.bookOf(other, books);
            if (other == col || theirs == null || !theirs.codeKey() || otherBook == null) {
                continue;
            }
            if (other.role.equals(col.role) || books.linkedFrom(otherBook).contains(book.id())) {
                return other;
            }
        }
        return null;
    }

    /**
     * A link guessed by the header, while of 20 and more different values less than a fifth is in the book: a text
     * by default, or nearly every row of the file would be turned down for one wrong guess.
     */
    static void demoteUnfound(List<Col> cols, Sheet sheet, SbpBooks books) {
        for (Col col : cols) {
            Book book = col.hidden ? null : SbpColumns.bookOf(col, books);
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
            if (distinct.size() < SbpColumns.UNFOUND_MIN) {
                continue;
            }
            int found = 0;
            for (String value : distinct) {
                if (books.lookup(book, value, By.ANY) != null) {
                    found++;
                }
            }
            if (found >= distinct.size() * SbpColumns.UNFOUND_SHARE) {
                continue;
            }
            col.role = SbpColumns.ROLE_TEXT;
            col.by = null;
            col.kind = null;
            col.fb = "";
            col.fbAuto = false;
            col.sibling = null;
            col.note = new Note(
                    SbpColumns.NOTE_UNFOUND, Map.of("book", book.name(), "found", found, "total", distinct.size()));
        }
    }
}
