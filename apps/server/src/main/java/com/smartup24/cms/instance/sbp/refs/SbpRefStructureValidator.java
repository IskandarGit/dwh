package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.instance.md.service.MdI18nService;
import com.smartup24.cms.instance.sbp.SbpPref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureDraft;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Checks a reference book a person sent — its name, the length of the code and the name, the columns — and returns
 * it ready to be stored. Every reason is collected, so the screen shows them all at once.
 */
@Component
public class SbpRefStructureValidator {

    /** The catalog keys of the titles of the built-in columns "code" and "name". */
    private static final List<String> BUILT_IN_KEYS = List.of("sbp.struct.code", "sbp.struct.name");

    private static final List<String> LANGUAGES = List.of("ru", "uz", "en");

    /** The name a request may give a column that is not saved yet: never a number — those are ids — nor a built-in part. */
    private static final Pattern NEW_KEY = Pattern.compile("[a-z][a-z0-9_-]{0,40}");

    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final MdI18nService i18n;

    public SbpRefStructureValidator(SbpRefRepository refs, SbpRefRowRepository rows, MdI18nService i18n) {
        this.refs = refs;
        this.rows = rows;
        this.i18n = i18n;
    }

    /**
     * The titles of the built-in columns in every language of the product, in lower case: an own column may not take
     * one of them, or the table of the book would show two columns under one title.
     */
    private Set<String> builtInNames() {
        Set<String> names = new HashSet<>();
        for (String language : LANGUAGES) {
            Map<String, String> dictionary = i18n.effectiveDictionary(language);
            for (String key : BUILT_IN_KEYS) {
                String title = dictionary.get(key);
                if (title != null) {
                    names.add(title.toLowerCase(Locale.ROOT));
                }
            }
        }
        return names;
    }

    /** @param existing the book being changed with its columns, or null for a new one */
    public StructureData check(StructureDraft draft, @Nullable Ref existing, List<Column> existingColumns) {
        List<FieldErrorItem> errors = new ArrayList<>();
        String name = draft.name() == null ? "" : draft.name().trim();
        checkName(name, existing, errors);
        boolean codeLenOk = inRange(draft.codeLen(), SbpPref.CODE_LEN_MAX);
        if (!codeLenOk) {
            errors.add(SbpRefErrors.field("codeLen", "code_len_range"));
        }
        if (!inRange(draft.nameLen(), SbpPref.NAME_LEN_MAX)) {
            errors.add(SbpRefErrors.field("nameLen", "name_len_range"));
        }
        if (existing != null && codeLenOk) {
            checkCodeLenFits(existing, draft.codeLen(), errors);
        }
        List<ColumnData> columns = checkColumns(draft, existing, existingColumns, errors);
        if (!errors.isEmpty()) {
            throw SbpRefErrors.refInvalid(errors);
        }
        String descr = draft.descr() == null ? "" : draft.descr().trim();
        return new StructureData(name, descr, draft.codeLen(), draft.codePad(), draft.nameLen(), columns);
    }

    private void checkName(String name, @Nullable Ref existing, List<FieldErrorItem> errors) {
        if (name.isEmpty()) {
            errors.add(SbpRefErrors.field("name", "ref_name_required"));
        } else if (name.length() > SbpPref.REF_NAME_MAX) {
            errors.add(SbpRefErrors.field("name", "ref_name_too_long", Map.of("len", SbpPref.REF_NAME_MAX)));
        } else if (refs.nameTaken(name, existing == null ? -1 : existing.id())) {
            errors.add(SbpRefErrors.field("name", "ref_name_taken", Map.of("name", name)));
        }
    }

    private void checkCodeLenFits(Ref existing, int codeLen, List<FieldErrorItem> errors) {
        Optional<String> longest = rows.longestCode(existing.id());
        if (longest.isPresent() && longest.get().length() > codeLen) {
            errors.add(
                    SbpRefErrors.field("codeLen", "code_len_too_short", Map.of("len", codeLen, "code", longest.get())));
        }
    }

    private List<ColumnData> checkColumns(
            StructureDraft draft, @Nullable Ref existing, List<Column> existingColumns, List<FieldErrorItem> errors) {
        Map<Long, Column> byId = new HashMap<>();
        existingColumns.forEach(c -> byId.put(c.id(), c));
        List<ColumnDraft> drafts = draft.columns() == null ? List.of() : draft.columns();
        Taken taken = new Taken(builtInNames(), partsOffered(drafts));
        List<ColumnData> out = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            ColumnDraft c = drafts.get(i);
            String field = "columns[" + i + "]";
            if (c == null) {
                errors.add(SbpRefErrors.field(field, "col_name_required", Map.of("no", i + 1)));
                continue;
            }
            Column live = c.id() == null ? null : byId.get(c.id());
            if (c.id() != null && live == null) {
                errors.add(SbpRefErrors.field(field, "col_unknown", Map.of("no", i + 1)));
                continue;
            }
            if (c.hidden() && live != null) {
                // A hidden column keeps what it was: only the fact of hiding is taken from the request.
                out.add(new ColumnData(
                        live.id(),
                        live.name(),
                        live.type(),
                        live.textLen(),
                        live.targetRefId(),
                        live.choices(),
                        live.required(),
                        true,
                        "",
                        live.parts()));
                continue;
            }
            if (c.hidden()) {
                // A new column hidden before it was saved is simply not created.
                continue;
            }
            out.add(checkColumn(c, i, live, taken, errors));
        }
        return out;
    }

    /**
     * What the columns of one request share.
     *
     * @param names the names taken so far, in lower case
     * @param parts what a composite column may be built of
     */
    private record Taken(Set<String> names, Set<String> parts) {}

    /**
     * What a composite column of the request may be built of: the code and the name of the row and the shown
     * columns that hold a text — not a tick and not another composite column.
     */
    private static Set<String> partsOffered(List<ColumnDraft> drafts) {
        Set<String> offered = new HashSet<>(List.of(SbpRefComposites.PART_CODE, SbpRefComposites.PART_NAME));
        // A name two columns of the request share names neither of them.
        Set<String> twice = new HashSet<>();
        for (ColumnDraft c : drafts) {
            ColType type = c == null ? null : ColType.of(c.type()).orElse(null);
            boolean holdsText = type != null && type != ColType.COMPOSITE && type != ColType.BOOL;
            if (c != null && !c.hidden() && holdsText && !partKey(c).isEmpty() && !offered.add(partKey(c))) {
                twice.add(partKey(c));
            }
        }
        offered.removeAll(twice);
        return offered;
    }

    /** How a composite column names this column as a part: by the id, and a new column — by the name the request gave it. */
    private static String partKey(ColumnDraft c) {
        if (c.id() != null) {
            return Long.toString(c.id());
        }
        String key = c.key() == null ? "" : c.key().strip();
        boolean free = !key.equals(SbpRefComposites.PART_CODE) && !key.equals(SbpRefComposites.PART_NAME);
        return free && NEW_KEY.matcher(key).matches() ? key : "";
    }

    /** The parts of a composite column: at least one, each offered by the request, none twice. */
    private static List<String> checkParts(
            ColumnDraft c, Set<String> offered, String field, String label, List<FieldErrorItem> errors) {
        List<String> parts = c.parts() == null
                ? List.of()
                : c.parts().stream()
                        .filter(Objects::nonNull)
                        .map(String::strip)
                        .filter(part -> !part.isEmpty())
                        .distinct()
                        .toList();
        if (parts.isEmpty()) {
            errors.add(SbpRefErrors.field(field + ".parts", "col_parts_required", Map.of("label", label)));
        } else if (!offered.containsAll(parts) || parts.contains(partKey(c))) {
            errors.add(SbpRefErrors.field(field + ".parts", "col_part_invalid", Map.of("label", label)));
        }
        return parts;
    }

    private ColumnData checkColumn(
            ColumnDraft c, int index, @Nullable Column live, Taken taken, List<FieldErrorItem> errors) {
        Set<String> names = taken.names();
        String field = "columns[" + index + "]";
        String name = c.name() == null ? "" : c.name().trim();
        String label = name.isEmpty() ? "№ " + (index + 1) : "«" + name + "»";
        if (name.isEmpty()) {
            errors.add(SbpRefErrors.field(field + ".name", "col_name_required", Map.of("no", index + 1)));
        } else if (name.length() > SbpPref.REF_NAME_MAX) {
            errors.add(SbpRefErrors.field(
                    field + ".name", "col_name_too_long", Map.of("label", label, "len", SbpPref.REF_NAME_MAX)));
        } else if (!names.add(name.toLowerCase(Locale.ROOT))) {
            errors.add(SbpRefErrors.field(field + ".name", "col_name_duplicate", Map.of("label", label)));
        }
        ColType type = ColType.of(c.type()).orElse(null);
        if (type == null) {
            errors.add(SbpRefErrors.field(field + ".type", "col_type_required", Map.of("label", label)));
            return ColumnData.plain(c.id(), name, ColType.TEXT, null, null, List.of(), c.required(), false);
        }
        Integer textLen = type == ColType.TEXT ? c.textLen() : null;
        if (type == ColType.TEXT && !inRange(textLen, SbpPref.TEXT_LEN_MAX)) {
            errors.add(SbpRefErrors.field(field + ".textLen", "col_text_len_range", Map.of("label", label)));
        }
        Long target = type == ColType.REF ? c.targetRefId() : null;
        if (type == ColType.REF) {
            checkTarget(target, field, label, errors);
        }
        List<String> choices = type == ColType.CHOICE ? cleanChoices(c.choices()) : List.of();
        if (type == ColType.CHOICE && choices.isEmpty()) {
            errors.add(SbpRefErrors.field(field + ".choices", "col_choices_required", Map.of("label", label)));
        }
        if (live != null && (live.type() != type || !Objects.equals(live.targetRefId(), target))) {
            if (rows.columnHasData(live.refId(), live.key())) {
                errors.add(SbpRefErrors.field(field + ".type", "col_type_locked", Map.of("label", label)));
            }
        }
        List<String> parts = type == ColType.COMPOSITE ? checkParts(c, taken.parts(), field, label, errors) : List.of();
        // A composite column is filled by the program: "required" says nothing about it.
        boolean required = type != ColType.COMPOSITE && c.required();
        return new ColumnData(c.id(), name, type, textLen, target, choices, required, false, partKey(c), parts);
    }

    private void checkTarget(@Nullable Long target, String field, String label, List<FieldErrorItem> errors) {
        Optional<Ref> book = target == null ? Optional.empty() : refs.find(target);
        // A column may point at its own book: a branch names its head office, a row of the same book.
        if (book.isEmpty() || book.get().archived()) {
            errors.add(SbpRefErrors.field(field + ".targetRefId", "col_ref_required", Map.of("label", label)));
        }
    }

    private static List<String> cleanChoices(@Nullable List<String> choices) {
        if (choices == null) {
            return List.of();
        }
        return choices.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    private static boolean inRange(@Nullable Integer value, int max) {
        return value != null && value >= 1 && value <= max;
    }
}
