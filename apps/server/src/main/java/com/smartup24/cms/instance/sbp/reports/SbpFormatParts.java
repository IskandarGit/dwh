package com.smartup24.cms.instance.sbp.reports;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** The document of a format of reports: the paint of one part and the whole format. */
public final class SbpFormatParts {

    private SbpFormatParts() {}

    /**
     * What a part is painted with; what is null is not said here and comes from the parts under it.
     *
     * @param fill the colour of the cell, "#RRGGBB"; empty — no fill, whatever the parts under say
     * @param color the colour of the text, "#RRGGBB"
     * @param dec how many decimals a value or a kind of values has
     * @param width how wide a column of a value or of labels is, in pixels of the screen
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Paint(
            @Nullable String fill,
            @Nullable String color,
            @Nullable Boolean bold,
            @Nullable Boolean italic,
            @Nullable Integer dec,
            @Nullable Integer width) {

        public static final Paint NONE = new Paint(null, null, null, null, null, null);

        /** This paint with the fill, the colour, the bold and the italic of another laid over it. */
        public Paint painted(@Nullable Paint over) {
            if (over == null) {
                return this;
            }
            return new Paint(
                    over.fill != null ? over.fill : fill,
                    over.color != null ? over.color : color,
                    over.bold != null ? over.bold : bold,
                    over.italic != null ? over.italic : italic,
                    dec,
                    width);
        }

        /** This paint with everything another says laid over it. */
        Paint merged(@Nullable Paint over) {
            if (over == null) {
                return this;
            }
            return new Paint(
                    over.fill != null ? over.fill : fill,
                    over.color != null ? over.color : color,
                    over.bold != null ? over.bold : bold,
                    over.italic != null ? over.italic : italic,
                    over.dec != null ? over.dec : dec,
                    over.width != null ? over.width : width);
        }

        /** The text is bold. Not named as a property: the document of a paint keeps "not said" apart from "no". */
        public boolean boldOn() {
            return Boolean.TRUE.equals(bold);
        }

        /** The text is italic. */
        public boolean italicOn() {
            return Boolean.TRUE.equals(italic);
        }

        /** The colour of the cell, six signs without "#"; null — none. */
        public @Nullable String fillHex() {
            return fill == null || fill.isEmpty() ? null : fill.substring(1);
        }

        /** The colour of the text, six signs without "#"; null — as everywhere. */
        public @Nullable String colorHex() {
            return color == null ? null : color.substring(1);
        }

        Paint withColor(String other) {
            return new Paint(fill, other, bold, italic, dec, width);
        }

        boolean empty() {
            return fill == null && color == null && bold == null && italic == null && dec == null && width == null;
        }
    }

    /**
     * A format.
     *
     * @param font "std" — the font of the program, "calibri", "arial", "times"
     * @param size the size of the letters, in pixels of the screen
     * @param titleSize the size of the title
     * @param rowH the height of a row
     * @param grid "rows" — a line under every row, "full" — lines around every cell
     * @param gridColor the colour of the lines
     * @param sepColor the colour of the lines between the groups of columns and after the labels
     * @param align how the numbers stand in a cell: "right" or "center"
     * @param headAlign how the heads of the groups of columns stand
     * @param dec the decimals of the numbers: "auto", "0", "1", "2" or "asis"
     * @param upper the head in capital letters
     * @param wrap the head is wrapped by words
     * @param showSub the line of the periods under the title is shown
     * @param stickyTotal the total stays in place under the head
     * @param repeat a label is written in every row, even when the row above carries it
     * @param wrapLabels a long label goes on to a second line
     * @param parts by a part of the report, see {@code PART_*}
     * @param kinds by a kind of values: "num", "cnt", "pct", "ratio"
     * @param measures by the key of a value, see {@link #valueKeys}
     * @param groups by the key of a cut of the columns: the columns under it
     * @param rows by the key of a row
     * @param labelW by the number of a column of labels, from 0: its width
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Format(
            @Nullable String font,
            @Nullable Integer size,
            @Nullable Integer titleSize,
            @Nullable Integer rowH,
            @Nullable String grid,
            @Nullable String gridColor,
            @Nullable String sepColor,
            @Nullable String align,
            @Nullable String headAlign,
            @Nullable String dec,
            @Nullable Boolean upper,
            @Nullable Boolean wrap,
            @Nullable Boolean showSub,
            @Nullable Boolean stickyTotal,
            @Nullable String zeroColor,
            @Nullable String negColor,
            @Nullable Boolean repeat,
            @Nullable Boolean wrapLabels,
            @Nullable Map<String, Paint> parts,
            @Nullable Map<String, Paint> kinds,
            @Nullable Map<String, Paint> measures,
            @Nullable Map<String, Paint> groups,
            @Nullable Map<String, Paint> rows,
            @Nullable Map<String, Paint> labelW) {

        public static final Format EMPTY = new Format(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);

        public Paint part(String key) {
            return of(parts, key);
        }

        public Paint kind(String key) {
            return of(kinds, key);
        }

        public Paint measure(String key) {
            return of(measures, key);
        }

        public Paint group(String key) {
            return of(groups, key);
        }

        public Paint row(String key) {
            return of(rows, key);
        }

        public Paint labelColumn(int at) {
            return of(labelW, Integer.toString(at));
        }

        public boolean fullGrid() {
            return SbpReportFormat.GRID_FULL.equals(grid);
        }

        private static Paint of(@Nullable Map<String, Paint> section, String key) {
            Paint paint = section == null ? null : section.get(key);
            return paint == null ? Paint.NONE : paint;
        }

        /** Nothing is set here. */
        public boolean empty() {
            return this.equals(EMPTY);
        }
    }
}
