package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Formula;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Link;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Note;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The record of a column of a load: what it holds and what a person set on it. */
public final class SbpColumnRecord {

    private SbpColumnRecord() {}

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
     * @param empty a link: what becomes of a row with an empty cell — {@link SbpColumns#EMPTY_LOAD},
     *     {@link SbpColumns#EMPTY_SKIP} or {@link SbpColumns#EMPTY_SPARE}; null — a column kept before the choice
     *     of three was there, see {@link #emptyMode()}
     * @param fbBy a link with a spare column: the field of the book the value of the spare column is looked for
     *     by — "code", "name", "any" or "kind:&lt;key of a kind of code&gt;"; null — by any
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
            @Nullable Boolean inReports,
            @Nullable String empty,
            @Nullable String fbBy) {

        /** A column kept before the choice "when a cell is empty" was there: it says so by {@code req} and {@code fb}. */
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
                @Nullable List<Link> links,
                @Nullable Boolean inReports) {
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
                    inReports,
                    null,
                    null);
        }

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
            return copy(name, List.of(), role, kind, measure, links, inReports);
        }

        /** The same column pointing elsewhere: at another book or role, by another kind of code. */
        public Column pointing(String role, @Nullable String kind) {
            return copy(name, examples, role, kind, measure, links, null);
        }

        /** The same column pointing at its book under another name, with other links further on. */
        public Column linked(String role, List<Link> links) {
            return copy(name, examples, role, kind, measure, links.isEmpty() ? null : links, null);
        }

        /** The same text column marked, or not, as a field of reports. */
        public Column reporting(boolean on) {
            return copy(name, examples, role, kind, measure, links, on ? Boolean.TRUE : null);
        }

        /** A text column that is loaded and that a person marked as a field of reports. */
        public boolean reported() {
            return !hidden && role.equals(SbpColumns.ROLE_TEXT) && Boolean.TRUE.equals(inReports);
        }

        /** The links of the column further on; none for a column that is no link. */
        public List<Link> linksOrNone() {
            return links == null || hidden || !link() ? List.of() : links;
        }

        /** The same column under another name in reports, counting in the measure given; null — as its name names. */
        public Column named(String name, @Nullable String measure) {
            return copy(name, examples, role, kind, measure, links, inReports);
        }

        /** The same column with its measure as the header names it. */
        public Column headerMeasured() {
            return copy(name, examples, role, kind, null, links, null);
        }

        public boolean link() {
            return role.startsWith(SbpColumns.ROLE_REF);
        }

        /**
         * What becomes of a row with an empty cell of the link: it is loaded with an empty value, it is not loaded,
         * or the value is taken from the spare column (empty there too — the row is loaded with an empty value). A
         * column kept before this choice was there says the same by its older settings: a spare column — the value
         * is taken from it; else "not required" — the row is loaded; else it is not.
         */
        public String emptyMode() {
            if (empty != null) {
                return empty;
            }
            if (!fb.isEmpty()) {
                return SbpColumns.EMPTY_SPARE;
            }
            return Boolean.FALSE.equals(req) ? SbpColumns.EMPTY_LOAD : SbpColumns.EMPTY_SKIP;
        }

        /** The letters of the spare column an empty cell is taken from; empty — none is in force. */
        public String spare() {
            return SbpColumns.EMPTY_SPARE.equals(emptyMode()) ? fb : "";
        }

        /**
         * A row with nothing in the cell of the link, nor in its spare column, is loaded with an empty value. A
         * column kept before the choice of three was there turns such a row down unless it is "not required",
         * whatever its spare column: what was counted with it is counted the same.
         */
        public boolean loadsEmpty() {
            return empty == null ? Boolean.FALSE.equals(req) : !SbpColumns.EMPTY_SKIP.equals(empty);
        }

        /** How the value of the spare column is looked for in the book of the link. */
        public SbpColumns.SpareWay spareWay() {
            if (fbBy == null || fbBy.equals(SbpColumns.SPARE_BY_ANY)) {
                // A value of the spare column may be of another kind ("if empty — the name from D").
                return new SbpColumns.SpareWay(SbpBookParts.By.ANY, kind);
            }
            if (fbBy.equals(SbpColumns.BY_NAME)) {
                return new SbpColumns.SpareWay(SbpBookParts.By.NAME, null);
            }
            String ofKind = fbBy.startsWith(SbpColumns.SPARE_BY_KIND)
                    ? fbBy.substring(SbpColumns.SPARE_BY_KIND.length())
                    : null;
            return new SbpColumns.SpareWay(SbpBookParts.By.CODE, ofKind);
        }

        private Column copy(
                String name,
                List<String> examples,
                String role,
                @Nullable String kind,
                @Nullable String measure,
                @Nullable List<Link> links,
                @Nullable Boolean inReports) {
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
                    inReports,
                    empty,
                    fbBy);
        }
    }
}
