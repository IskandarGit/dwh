package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Kind;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpColumnsViews.ColumnEdit;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures.Known;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The changes a person makes to the columns of a load: the role, the link, the measure. */
public final class SbpColumnEdits {

    private SbpColumnEdits() {}

    static Kind kind(ColType type) {
        return switch (type) {
            case TEXT -> Kind.TEXT;
            case CODE -> Kind.CODE;
            case REF -> Kind.REF;
            case COMPOSITE -> Kind.COMPOSITE;
            case NUMBER, DATE, BOOL, CHOICE -> Kind.OTHER;
        };
    }

    static Map<String, String> texts(Map<String, Object> vals) {
        Map<String, String> texts = new HashMap<>();
        vals.forEach((key, value) -> {
            if (value != null) {
                texts.put(key, String.valueOf(value));
            }
        });
        return texts;
    }

    static void apply(ColumnEdit change, List<Col> cols, SbpBooks books, List<Known> offered) {
        String letters = change.letters() == null ? "" : change.letters().strip();
        Col col = cols.stream()
                .filter(one -> one.letters.equals(letters))
                .findFirst()
                .orElseThrow(() -> SbpLoadErrors.columnUnknown(letters));
        String name = change.name();
        if (name != null) {
            String clean = SbpSheet.clean(name);
            if (clean.length() > SbpPref.COLUMN_NAME_LEN_MAX) {
                throw SbpLoadErrors.columnNameTooLong(letters, SbpPref.COLUMN_NAME_LEN_MAX);
            }
            col.name = clean.isEmpty() ? col.fileName : clean;
        }
        if (change.hidden() != null) {
            col.hidden = change.hidden();
        }
        String role = change.role();
        if (role != null && !role.equals(col.role)) {
            setRole(col, role, books);
        }
        applyLink(change, col, cols, books);
        Integer unit = change.unit();
        if (unit != null) {
            if (!SbpLoadColumnsService.UNITS.contains(unit)) {
                throw SbpLoadErrors.columnSettingInvalid(letters);
            }
            col.unit = unit;
        }
        String measure = change.measure();
        if (measure != null) {
            setMeasure(col, measure, cols, offered);
        }
        Boolean inReports = change.inReports();
        if (inReports != null) {
            if (!col.role.equals(SbpColumns.ROLE_TEXT)) {
                throw SbpLoadErrors.columnSettingInvalid(letters);
            }
            col.inReports = inReports;
        }
    }

    /**
     * Sets the measure of a column: one of the offered ones of its kind, or (an empty text) the one its header
     * names. The loaded columns of the sheet that count in the same measure as this one go with it: the months of
     * one plan are one measure, and a person says so once.
     */
    static void setMeasure(Col col, String measure, List<Col> cols, List<Known> offered) {
        if (col.hidden || !SbpMeasures.measuredRole(col.role)) {
            throw SbpLoadErrors.columnSettingInvalid(col.letters);
        }
        boolean id = col.role.equals(SbpColumns.ROLE_ID);
        String wanted = SbpMeasures.key(SbpSheet.clean(measure));
        String chosen = wanted.isEmpty()
                ? null
                : offered.stream()
                        .filter(one ->
                                one.id() == id && SbpMeasures.key(one.name()).equals(wanted))
                        .map(Known::name)
                        .findFirst()
                        .orElseThrow(() -> SbpLoadErrors.columnSettingInvalid(col.letters));
        String now = SbpMeasures.key(SbpMeasures.name(col.measure, col.name, col.fileName, col.role));
        for (Col one : cols) {
            boolean together = !one.hidden
                    && one.role.equals(col.role)
                    && SbpMeasures.key(SbpMeasures.name(one.measure, one.name, one.fileName, one.role))
                            .equals(now);
            if (!together) {
                continue;
            }
            boolean asHeader = chosen == null
                    || SbpMeasures.key(SbpMeasures.named(one.name, one.fileName, one.role))
                            .equals(wanted);
            one.measure = asHeader ? null : chosen;
        }
    }

    /** A column that turns to another book loses the settings found for the old one. */
    static void setRole(Col col, String role, SbpBooks books) {
        Target target = Target.of(role);
        boolean known = target == null
                ? SbpLoadColumnsService.PLAIN_ROLES.contains(role)
                        || (role.equals(SbpColumns.ROLE_CALC) && col.formula != null)
                : roleOfFamily(target, books);
        if (!known) {
            throw SbpLoadErrors.columnRoleInvalid(col.letters);
        }
        Target old = Target.of(col.role);
        if (target == null || old == null || old.bookId() != target.bookId()) {
            col.links = null;
        }
        if (target != null && (old == null || old.bookId() != target.bookId())) {
            col.by = null;
            col.kind = null;
            col.sibling = null;
            // Another book has other fields to look a spare value for by.
            col.fbBy = null;
            if (old == null) {
                // A column a person makes a link now is under the choice "when a cell is empty" from the start, as
                // a link of a new file is: the row with an empty cell is loaded, and no spare column is chosen.
                col.legacy = false;
                col.empty = SbpColumns.EMPTY_LOAD;
                col.req = Boolean.FALSE;
                col.reqSet = false;
                col.fb = "";
                col.fbAuto = false;
                col.fbSet = false;
            } else if (col.legacy) {
                col.req = null;
                col.reqSet = false;
                if (col.fbAuto) {
                    col.fb = "";
                    col.fbAuto = false;
                }
            }
        }
        if (target == null) {
            // What is chosen for an empty cell is of a link: a column that became something else has none.
            col.empty = null;
            col.fbBy = null;
            col.legacy = false;
            col.fb = "";
            col.fbAuto = false;
            col.fbSet = false;
        }
        col.role = role;
        // A measure was chosen for a number or a number of a document: another kind of column does not keep it.
        col.measure = null;
        // The mark "a field of reports" is of a text: a column that became something else is marked anew.
        col.inReports = null;
    }

    static boolean roleOfFamily(Target target, SbpBooks books) {
        Book book = books.book(target.bookId());
        if (book == null) {
            return false;
        }
        if (target.roleId() == 0) {
            return true;
        }
        for (Book member : books.family(book)) {
            for (BookRole role : member.roles()) {
                if (role.id() == target.roleId()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A spare column is another column of the file that is loaded and holds what the file itself wrote. */
    private static boolean spareFits(Col col, String fb, List<Col> cols) {
        return cols.stream()
                .anyMatch(one ->
                        one != col && one.letters.equals(fb) && !one.hidden && !one.role.equals(SbpColumns.ROLE_CALC));
    }

    static void applyLink(ColumnEdit change, Col col, List<Col> cols, SbpBooks books) {
        String by = change.by();
        Boolean req = change.req();
        String fb = change.fb();
        String kind = change.kind();
        String empty = change.empty();
        String fbBy = change.fbBy();
        if (by == null && req == null && fb == null && kind == null && empty == null && fbBy == null) {
            return;
        }
        if (!col.link()) {
            throw SbpLoadErrors.columnNotLink(col.letters);
        }
        if (by != null) {
            if (!by.equals(SbpColumns.BY_CODE) && !by.equals(SbpColumns.BY_NAME)) {
                throw SbpLoadErrors.columnSettingInvalid(col.letters);
            }
            col.by = by;
            if (by.equals(SbpColumns.BY_NAME)) {
                col.kind = null;
            }
        }
        if (kind != null) {
            // An empty kind is the own code of the book; any other must be a kind of code of the book of the column.
            if (!kind.isEmpty() && !SbpColumns.kindKnown(col.role, kind, books)) {
                throw SbpLoadErrors.columnSettingInvalid(col.letters);
            }
            col.kind = kind.isEmpty() ? null : kind;
            col.by = SbpColumns.BY_CODE;
        }
        if (req != null) {
            col.req = req;
            col.reqSet = true;
            if (empty == null && col.empty != null) {
                col.empty = req ? SbpColumns.EMPTY_SKIP : SbpColumns.EMPTY_LOAD;
            }
        }
        if (empty != null) {
            setEmpty(col, empty);
        }
        if (fb != null) {
            if (!fb.isEmpty() && !spareFits(col, fb, cols)) {
                throw SbpLoadErrors.columnSettingInvalid(col.letters);
            }
            col.fb = fb;
            col.fbAuto = false;
            col.fbSet = true;
            if (empty == null && col.empty != null && !fb.isEmpty()) {
                col.empty = SbpColumns.EMPTY_SPARE;
                col.req = Boolean.FALSE;
            }
        }
        if (fbBy != null) {
            col.fbBy = spareBy(col, fbBy, books);
        }
    }

    /**
     * One of three for an empty cell of a link: the row is loaded with an empty value, the row is not loaded, or the
     * value is taken from another column. The first two leave no spare column; the third keeps the one chosen
     * before and waits for a person to name one. From here on the program guesses nothing for the column.
     */
    private static void setEmpty(Col col, String empty) {
        boolean spare = empty.equals(SbpColumns.EMPTY_SPARE);
        if (!spare && !empty.equals(SbpColumns.EMPTY_LOAD) && !empty.equals(SbpColumns.EMPTY_SKIP)) {
            throw SbpLoadErrors.columnSettingInvalid(col.letters);
        }
        col.empty = empty;
        col.legacy = false;
        col.req = empty.equals(SbpColumns.EMPTY_SKIP);
        col.reqSet = true;
        col.fbAuto = false;
        col.fbSet = true;
        if (!spare) {
            col.fb = "";
            col.fbBy = null;
        }
    }

    /** The field of the book a spare value is looked for by: the code, the name, anything, or a kind of code of the book. */
    private static @org.jspecify.annotations.Nullable String spareBy(Col col, String fbBy, SbpBooks books) {
        if (fbBy.isEmpty() || fbBy.equals(SbpColumns.SPARE_BY_ANY)) {
            return fbBy.isEmpty() ? null : fbBy;
        }
        if (fbBy.equals(SbpColumns.BY_CODE) || fbBy.equals(SbpColumns.BY_NAME)) {
            return fbBy;
        }
        boolean kind = fbBy.startsWith(SbpColumns.SPARE_BY_KIND)
                && SbpColumns.kindKnown(col.role, fbBy.substring(SbpColumns.SPARE_BY_KIND.length()), books);
        if (!kind) {
            throw SbpLoadErrors.columnSettingInvalid(col.letters);
        }
        return fbBy;
    }
}
