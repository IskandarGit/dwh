package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadViews.SheetView;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.InputStreamSource;

/** Small parts of bringing a file: the file as it came, the answer about a load, the place of a header typed by a person. */
public final class SbpLoadParts {

    private SbpLoadParts() {}

    /**
     * A file as it came from the form.
     *
     * @param replaceOf the loaded load the file takes the place of; null — of none
     * @param periodOf the loaded load the file is a new period of; null — of none
     */
    public record Upload(
            boolean present,
            @Nullable String fileName,
            InputStreamSource content,
            @Nullable Long replaceOf,
            @Nullable Long periodOf) {}

    /**
     * A load as its screen shows it.
     *
     * @param sheetView the chosen sheet; null — no sheet is chosen yet
     */
    public record LoadView(Load load, @Nullable SheetView sheetView) {}

    /**
     * Takes the file: it must be a readable xlsx workbook. The first sheet is chosen at once when it holds
     * anything, and the header is looked for on it.
     */
    /** The name of a file without the folders a sender may put before it. */
    static String baseName(@Nullable String sent) {
        if (sent == null) {
            return "";
        }
        int slash = Math.max(sent.lastIndexOf('/'), sent.lastIndexOf((char) 0x5c));
        return sent.substring(slash + 1).strip();
    }

    /** "B3" and a last row as the place of a header; the letters may be typed in another keyboard layout. */
    static Header header(String firstCell, @Nullable Integer lastRow) {
        StringBuilder latin = new StringBuilder();
        for (char letter : firstCell.toUpperCase(Locale.ROOT).toCharArray()) {
            latin.append(SbpLoadService.LOOK_ALIKE.getOrDefault(letter, letter));
        }
        Matcher cell = SbpLoadService.CELL.matcher(latin.toString().strip());
        if (!cell.matches() || Integer.parseInt(cell.group(2)) < 1) {
            throw SbpLoadErrors.headerCellInvalid(firstCell);
        }
        int top = Integer.parseInt(cell.group(2));
        if (lastRow == null || lastRow < top) {
            throw SbpLoadErrors.headerLastRowInvalid(top);
        }
        if (lastRow - top + 1 > SbpPref.HEADER_MAX_ROWS) {
            throw SbpLoadErrors.headerTooTall(SbpPref.HEADER_MAX_ROWS);
        }
        if (lastRow > SbpPref.HEADER_WINDOW_ROWS) {
            throw SbpLoadErrors.headerTooLow(SbpPref.HEADER_WINDOW_ROWS);
        }
        return new Header(top - 1, lastRow - 1, SbpSheet.columnIndex(cell.group(1)));
    }

    static @Nullable Long before(@Nullable String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(cursor.strip());
        } catch (NumberFormatException notNumber) {
            throw SbpLoadService.withCause(SbpLoadErrors.cursorInvalid(), notNumber);
        }
    }

    static Map<Character, Character> lookAlike() {
        Map<Character, Character> pairs = new HashMap<>();
        for (String line : SbpSheet.resourceLines("/sbp/cell-letters.txt")) {
            String[] pair = line.split("=");
            if (pair.length != 2 || pair[0].length() != 1 || pair[1].length() != 1) {
                throw new IllegalStateException("A line of cell-letters.txt is not <letter>=<letter>: " + line);
            }
            pairs.put(pair[0].charAt(0), pair[1].charAt(0));
        }
        return Map.copyOf(pairs);
    }
}
