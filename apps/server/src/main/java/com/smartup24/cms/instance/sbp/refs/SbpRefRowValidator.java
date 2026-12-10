package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.loads.SbpBookNames;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Row;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowDraft;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Checks a row a person sent and returns it ready to be stored: the code is trimmed and, when the book says so,
 * padded with zeros on the left; a code is unique in its book; the composite columns are filled by the program; a
 * row has a name of its own, or columns that give it one (the suffix, the type, a composite column); two rows may
 * not differ by the code alone. Every reason is collected, so the screen shows them all at once.
 */
@Component
public class SbpRefRowValidator {

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final SbpRefComposites composites;

    public SbpRefRowValidator(SbpRefRepository refs, SbpRefRowRepository rows, SbpRefComposites composites) {
        this.refs = refs;
        this.rows = rows;
        this.composites = composites;
    }

    /** The code as it is stored: trimmed and padded with zeros to the length of the book when it asks for that. */
    public static String normalizeCode(Ref ref, @Nullable String code) {
        String trimmed = code == null ? "" : code.trim();
        if (!trimmed.isEmpty() && ref.codePad() && trimmed.length() < ref.codeLen()) {
            return "0".repeat(ref.codeLen() - trimmed.length()) + trimmed;
        }
        return trimmed;
    }

    /**
     * @param columns every column of the book, hidden ones too
     * @param current the row being changed, or null for a new one
     */
    public RowData check(Ref ref, List<Column> columns, RowDraft draft, @Nullable Row current) {
        return check(ref, columns, draft, current, new Batch(false));
    }

    /** What the rows of one sheet share while they are checked one after another. */
    public Batch batch() {
        return new Batch(true);
    }

    /**
     * The same for one row of many: what the rows share is read once for all of them.
     *
     * @param batch what the rows of one sheet share; every row that passes is stored by the caller
     */
    public RowData check(Ref ref, List<Column> columns, RowDraft draft, @Nullable Row current, Batch batch) {
        List<FieldErrorItem> errors = new ArrayList<>();
        long rowId = current == null ? -1 : current.id();
        String code = normalizeCode(ref, draft.code());
        checkCode(ref, code, rowId, errors);
        String name = draft.name() == null ? "" : draft.name().trim();
        if (name.length() > ref.nameLen()) {
            errors.add(SbpRefErrors.field("name", "row_name_too_long", Map.of("len", ref.nameLen())));
        }
        // Where the error of the name stands among the others: before the errors of the values, as the form shows them.
        int nameAt = errors.size();
        Map<String, Object> sent = draft.vals() == null ? Map.of() : draft.vals();
        Map<String, Object> typed = new LinkedHashMap<>();
        for (Column c : columns) {
            if (c.hidden()) {
                // The values of a hidden column stay as they are.
                if (current != null && current.vals().containsKey(c.key())) {
                    typed.put(c.key(), current.vals().get(c.key()));
                }
                continue;
            }
            // A composite column is not typed: the program builds it of the other values below.
            Object value =
                    c.type() == ColType.COMPOSITE ? null : checkValue(ref, c, sent.get(c.key()), rowId, code, errors);
            if (value != null) {
                typed.put(c.key(), value);
            }
        }
        Map<String, Object> vals = composites.fill(ref, columns, code, name, typed, batch.names);
        // A row may have no name of its own when its other columns give it one: the type, the purpose, the suffix
        // or the note ("head office" of a bank is named by its type alone), or a composite column — the row then
        // goes by the text the program built.
        boolean named = !name.isEmpty()
                || namedByColumns(columns, vals)
                || !SbpRefComposites.shownName(name, vals, columns).isEmpty();
        if (!named) {
            errors.add(nameAt, SbpRefErrors.field("name", "row_name_required"));
        }
        if (errors.isEmpty()) {
            findTwin(ref, columns, name, vals, rowId, batch)
                    .ifPresent(twin -> errors.add(SbpRefErrors.field("name", "row_twin", Map.of("code", twin))));
        }
        if (!errors.isEmpty()) {
            throw SbpRefErrors.rowInvalid(errors);
        }
        if (batch.sheet && name.isEmpty()) {
            batch.nameless(ref, columns).putIfAbsent(valuesKey(columns, vals), code);
        }
        return new RowData(code, name, vals);
    }

    /**
     * Whether the columns the full name of a row is built from hold something: of several columns named alike the
     * first one counts, as in the full name itself; a tick is not a name.
     */
    private static boolean namedByColumns(List<Column> columns, Map<String, Object> vals) {
        for (Pattern part : SbpBookNames.nameParts()) {
            for (Column c : columns) {
                if (part.matcher(c.name()).find()) {
                    Object value = vals.get(c.key());
                    if (value != null
                            && !(value instanceof Boolean)
                            && !String.valueOf(value).isBlank()) {
                        return true;
                    }
                    break;
                }
            }
        }
        return false;
    }

    private void checkCode(Ref ref, String code, long rowId, List<FieldErrorItem> errors) {
        if (code.isEmpty()) {
            errors.add(SbpRefErrors.field("code", "row_code_required"));
            return;
        }
        if (code.length() > ref.codeLen()) {
            errors.add(SbpRefErrors.field("code", "row_code_too_long", Map.of("code", code, "len", ref.codeLen())));
        }
        Optional<Row> same = rows.findByCode(ref.id(), code);
        if (same.isPresent() && same.get().id() != rowId) {
            errors.add(SbpRefErrors.field("code", "row_code_taken", Map.of("code", code)));
        }
    }

    /** The value as it is stored, or null when the cell is empty. */
    private @Nullable Object checkValue(
            Ref ref, Column c, @Nullable Object raw, long rowId, String code, List<FieldErrorItem> errors) {
        String field = "vals." + c.key();
        String text = raw == null ? "" : String.valueOf(raw).trim();
        boolean empty = text.isEmpty() || (c.type() == ColType.BOOL && !isTrue(raw));
        if (c.required() && empty) {
            errors.add(SbpRefErrors.field(field, "val_required", Map.of("name", c.name())));
            return null;
        }
        if (empty) {
            // An unticked box is stored as "no", an empty cell of any other kind is not stored.
            return c.type() == ColType.BOOL && raw != null && !text.isEmpty() ? Boolean.FALSE : null;
        }
        return switch (c.type()) {
            case TEXT -> checkText(c, text, field, errors);
            case NUMBER -> checkNumber(c, text, field, errors);
            case DATE -> checkDate(c, text, field, errors);
            case BOOL -> Boolean.TRUE;
            case CHOICE -> checkChoice(c, text, field, errors);
            case REF -> checkLink(ref, c, text, code, field, errors);
            case CODE -> checkKindCodes(ref, c, text, field, rowId, errors);
            case COMPOSITE -> throw new IllegalStateException("A composite column is built, never checked");
        };
    }

    /**
     * The codes the row goes by in another kind of code, one or several through a semicolon: a code is no longer
     * than a code may be and belongs to no other row of the book, or a value of a file would count in two rows.
     */
    private Object checkKindCodes(
            Ref ref, Column c, String text, String field, long rowId, List<FieldErrorItem> errors) {
        List<String> codes = SbpBookNames.kindCodes(text);
        for (String code : codes) {
            if (code.length() > SbpPref.CODE_LEN_MAX) {
                errors.add(SbpRefErrors.field(
                        field,
                        "val_code_too_long",
                        Map.of("name", c.name(), "code", code, "len", SbpPref.CODE_LEN_MAX)));
                continue;
            }
            rows.findByKindCode(ref.id(), c.key(), code, rowId)
                    .ifPresent(other -> errors.add(SbpRefErrors.field(
                            field, "val_code_taken", Map.of("name", c.name(), "code", code, "row", other.code()))));
        }
        return String.join("; ", codes);
    }

    private static boolean isTrue(@Nullable Object raw) {
        return Boolean.TRUE.equals(raw) || "true".equals(String.valueOf(raw));
    }

    private static Object checkText(Column c, String text, String field, List<FieldErrorItem> errors) {
        if (c.textLen() != null && text.length() > c.textLen()) {
            errors.add(SbpRefErrors.field(field, "val_too_long", Map.of("name", c.name(), "len", c.textLen())));
        }
        return text;
    }

    private static @Nullable Object checkNumber(Column c, String text, String field, List<FieldErrorItem> errors) {
        try {
            return new BigDecimal(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            errors.add(SbpRefErrors.field(field, "val_not_number", Map.of("name", c.name(), "value", text)));
            return null;
        }
    }

    private static @Nullable Object checkDate(Column c, String text, String field, List<FieldErrorItem> errors) {
        if (ISO_DATE.matcher(text).matches() && isCalendarDay(text)) {
            return text;
        }
        errors.add(SbpRefErrors.field(field, "val_not_date", Map.of("name", c.name())));
        return null;
    }

    /** Whether a text of the form 2026-02-30 names a day that exists. */
    private static boolean isCalendarDay(String text) {
        try {
            LocalDate.parse(text);
            return true;
        } catch (DateTimeParseException e) {
            // The answer to the question asked: this text is not a day of the calendar.
            return false;
        }
    }

    private static Object checkChoice(Column c, String text, String field, List<FieldErrorItem> errors) {
        if (!c.choices().contains(text)) {
            errors.add(SbpRefErrors.field(field, "val_not_in_choices", Map.of("name", c.name(), "value", text)));
        }
        return text;
    }

    /**
     * A link holds the code of a row of the book it points at. A column that points at its own book may hold the
     * code of the very row it stands in: a head office is its own head office.
     */
    private Object checkLink(Ref ref, Column c, String text, String code, String field, List<FieldErrorItem> errors) {
        long target = c.targetRefId() == null ? -1 : c.targetRefId();
        boolean itself = target == ref.id() && text.equals(code);
        if (!itself && rows.findByCode(target, text).isEmpty()) {
            String book = refs.find(target).map(Ref::name).orElse("?");
            errors.add(
                    SbpRefErrors.field(field, "val_ref_missing", Map.of("name", c.name(), "value", text, "ref", book)));
        }
        return text;
    }

    /**
     * The code of a row with the same name and the same values in every visible column: the new row would differ
     * by the code alone. Among the rows of a sheet without names the twin is looked up in what the sheet has read
     * once, not asked of the database row after row.
     */
    private Optional<String> findTwin(
            Ref ref, List<Column> columns, String name, Map<String, Object> vals, long rowId, Batch batch) {
        String key = valuesKey(columns, vals);
        if (batch.sheet && name.isEmpty()) {
            return Optional.ofNullable(batch.nameless(ref, columns).get(key));
        }
        return rows.findByName(ref.id(), name, rowId).stream()
                .filter(other -> valuesKey(columns, other.vals()).equals(key))
                .map(Row::code)
                .findFirst();
    }

    /** The values of the visible columns as one text: two rows are twins when their texts are the same. */
    private static String valuesKey(List<Column> columns, Map<String, Object> vals) {
        StringBuilder key = new StringBuilder();
        for (Column c : columns) {
            if (c.hidden()) {
                continue;
            }
            Object value = vals.get(c.key());
            String text = value == null ? "" : String.valueOf(value).trim();
            if (c.type() == ColType.NUMBER && value != null) {
                text = new BigDecimal(text).stripTrailingZeros().toPlainString();
            }
            // The values are kept apart by a sign no stored text can hold.
            key.append(text).append((char) 0);
        }
        return key.toString();
    }

    /** What the rows of one piece of work share: the reader of names and, for a sheet, its rows without names. */
    public final class Batch {

        private final SbpRefComposites.Names names = composites.names();
        private final boolean sheet;
        private @Nullable Map<String, String> nameless;

        private Batch(boolean sheet) {
            this.sheet = sheet;
        }

        /** The codes of the rows of the book without names, by the text of their values: read once, then kept in step. */
        private Map<String, String> nameless(Ref ref, List<Column> columns) {
            Map<String, String> known = nameless;
            if (known == null) {
                known = new HashMap<>();
                for (Row row : rows.findByName(ref.id(), "", -1)) {
                    known.putIfAbsent(valuesKey(columns, row.vals()), row.code());
                }
                nameless = known;
            }
            return known;
        }
    }
}
