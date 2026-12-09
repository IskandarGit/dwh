package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookCol;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.By;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Hit;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Note;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The guess of how a column is tied to a reference book: by code or by name, its sibling, whether it is required and what stands in for an empty cell. */
public final class SbpColumnLinkGuess {

    private SbpColumnLinkGuess() {}

    /**
     * By code or by name: by what more of the different values of the column are found in the book. A book with
     * several kinds of code is tried by each: the kind more values are found by than by the own code and by name
     * is the kind the column is written in.
     */
    static void guessBy(List<Col> cols, Sheet sheet, SbpBooks books) {
        for (Col col : cols) {
            if (!col.link() || col.by != null) {
                continue;
            }
            col.kind = null;
            Book book = SbpColumns.bookOf(col, books);
            if (book == null) {
                col.by = SbpColumns.BY_CODE;
                continue;
            }
            List<BookCol> kinds = SbpBookNames.kinds(book);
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
            col.by = byName > byCode ? SbpColumns.BY_NAME : SbpColumns.BY_CODE;
            int most = Math.max(byCode, byName);
            for (int kind = 0; kind < byKind.length; kind++) {
                if (byKind[kind] > most) {
                    most = byKind[kind];
                    col.kind = kinds.get(kind).key();
                    col.by = SbpColumns.BY_CODE;
                }
            }
        }
    }

    /**
     * None of 20 and more values is in the guessed book, while nine tenths of them are in its sibling: the sibling
     * is taken.
     */
    static void guessSibling(List<Col> cols, Sheet sheet, SbpBooks books) {
        List<Integer> rows = sheet.dataRows();
        for (Col col : cols) {
            Book book = col.hidden ? null : SbpColumns.bookOf(col, books);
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
            if (values.size() < SbpColumns.NONE_FOUND_MIN) {
                continue;
            }
            By by = SbpColumns.BY_NAME.equals(col.by) ? By.NAME : By.CODE;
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
                if (found >= values.size() * SbpColumns.SIBLING_SHARE && (best == null || found > bestFound)) {
                    best = sibling;
                    bestFound = found;
                }
            }
            if (best == null) {
                continue;
            }
            col.role = SbpColumns.ROLE_REF + best.id();
            col.by = null;
            col.kind = null;
            col.req = null;
            col.sibling = new Note(
                    SbpColumns.NOTE_SIBLING, Map.of("found", bestFound, "total", values.size(), "book", book.name()));
            guessBy(List.of(col), sheet, books);
        }
    }

    record Found(int total, int byCode, int byName) {

        boolean codeKey() {
            return byCode >= Math.max(1, total * SbpColumns.CODE_KEY_SHARE);
        }
    }

    /**
     * A link nobody chose anything for loads the rows with an empty cell: reports show them in the row "(empty)".
     * A link kept before this choice was there is left to the older guesses.
     */
    /**
     * A column that is not loaded any more, or that the file works out itself, is nobody's spare column: a link that
     * pointed at it has none, and says so, instead of naming a column whose values are never taken. A link kept
     * before the choice "when a cell is empty" was there keeps what it was kept with, as it always did: with its
     * spare column taken away the program would choose it another one.
     */
    static void dropLostSpare(List<Col> cols) {
        for (Col col : cols) {
            if (!col.link() || col.fb.isEmpty() || col.legacy) {
                continue;
            }
            boolean lost = cols.stream()
                    .anyMatch(
                            one -> one.letters.equals(col.fb) && (one.hidden || one.role.equals(SbpColumns.ROLE_CALC)));
            if (lost) {
                col.fb = "";
                col.fbAuto = false;
            }
        }
    }

    static void loadEmpty(List<Col> cols) {
        for (Col col : cols) {
            if (col.link() && col.empty == null && !col.legacy) {
                col.empty = SbpColumns.EMPTY_LOAD;
                col.req = Boolean.FALSE;
            }
        }
    }

    /**
     * The guess for a link kept before the choice "when a cell is empty" was there: a row with an empty cell of a
     * required link is not loaded; required are the first link — the key of the row — and the links that have no
     * empty cell in the file.
     */
    static void guessReq(List<Col> cols, Sheet sheet) {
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

    static boolean noEmptyCell(Sheet sheet, int column) {
        for (int row = sheet.first(); row < sheet.rows(); row++) {
            if (sheet.at(row, column) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * For a link kept before the choice "when a cell is empty" was there, with empty cells: the column an empty
     * cell is taken from; the program chooses none for a link of a newer file. It is a link to a book tied to the book
     * of the key, and its values in the rows with an empty key are found in the book of the key in nine cases of
     * ten — with at least one found for a reason stronger than a code that happens to be the same.
     */
    static void guessBackup(List<Col> cols, Sheet sheet, SbpBooks books) {
        List<Integer> rows = sheet.dataRows();
        List<Col> links = cols.stream().filter(col -> !col.hidden && col.link()).toList();
        for (Col key : links) {
            Book keyBook = SbpColumns.bookOf(key, books);
            if (!key.legacy || !key.fb.isEmpty() || key.fbSet || keyBook == null) {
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
                Book otherBook = other == key ? null : SbpColumns.bookOf(other, books);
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
                if (strong > 0 && found >= empty.size() * SbpColumns.BACKUP_SHARE && better) {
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
