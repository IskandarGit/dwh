package com.smartup24.cms.instance.sbp.refs;

import com.smartup24.cms.core.error.FieldErrorItem;
import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.error.ApiException;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColType;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Column;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.ColumnDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.Ref;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowData;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.RowDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefModel.StructureDraft;
import com.smartup24.cms.instance.sbp.refs.SbpRefService.RefView;
import com.smartup24.cms.instance.sbp.refs.SbpRefSheetReader.CellText;
import com.smartup24.cms.instance.sbp.refs.SbpRefSheetReader.SheetData;
import com.smartup24.cms.instance.sbp.refs.SbpRefSheetReader.SheetRow;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fills a reference book from a sheet of an xlsx file. A person says which column of the sheet is the code, which is
 * the name and which go to the own columns of the book (or become new text columns). A sheet may have no column of
 * names: a row then goes by the composite column of the book. A sheet may have no column of codes: the program
 * gives every row the next whole number after the largest one the book holds. Every row passes the checks of a row
 * typed by hand ({@link SbpRefRowValidator}), which also fills its composite columns; a row is either added or
 * refused with its reasons — none is lost silently.
 */
@Service
public class SbpRefImportService {

    /** How many refused rows the answer lists; the count of refused rows is always exact. */
    public static final int MAX_LISTED = 1000;

    /** The length of a text column made from a column of the sheet. */
    private static final int NEW_COLUMN_LEN = 1000;

    private static final int SAMPLE_ROWS = 3;

    /** The file of the words that mean "yes" in a yes/no column of a sheet: data, one word per line. */
    private static final String YES_WORDS = "/sbp/yes-words.txt";

    private static final Set<String> YES = yesWords();

    private static final Pattern DOTTED_DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");

    private final SbpRefService books;
    private final SbpRefRepository refs;
    private final SbpRefRowRepository rows;
    private final SbpRefRowValidator validator;
    private final SbpRefSheetReader reader;
    private final AuditActorContext actors;

    public SbpRefImportService(
            SbpRefService books,
            SbpRefRepository refs,
            SbpRefRowRepository rows,
            SbpRefRowValidator validator,
            SbpRefSheetReader reader,
            AuditActorContext actors) {
        this.books = books;
        this.refs = refs;
        this.rows = rows;
        this.validator = validator;
        this.reader = reader;
        this.actors = actors;
    }

    /** A column of the sheet: its index, its header and the first values under it. */
    public record SheetColumn(int index, String name, List<String> samples) {}

    /** What the sheet holds, shown before anything is loaded. */
    public record Preview(List<String> sheets, String sheet, int headerRow, List<SheetColumn> columns, int rowCount) {}

    /**
     * Where the values come from, by the index of a sheet column.
     *
     * @param codeColumn the sheet column of the codes; null — the sheet has none, the program numbers the rows
     * @param nameColumn the sheet column of the names; null — the sheet has none
     * @param columns own column of the book -> sheet column
     * @param newColumns sheet columns that become new text columns of the book, named by their headers
     */
    public record Mapping(
            @Nullable Integer codeColumn,
            @Nullable Integer nameColumn,
            Map<Long, Integer> columns,
            List<Integer> newColumns) {}

    /** A row of the sheet that was not added, with every reason. */
    public record Refused(int rowNo, List<FieldErrorItem> errors) {}

    /**
     * @param refusedCount how many rows were refused; {@code refused} lists the first {@link #MAX_LISTED} of them
     */
    public record Result(String sheet, int added, int refusedCount, List<Refused> refused, RefView ref) {}

    @Transactional(readOnly = true)
    public Preview preview(long refId, InputStream content, @Nullable String sheetName) {
        books.requireLive(refId);
        SheetData sheet = reader.read(content, sheetName);
        List<SheetColumn> columns = new ArrayList<>();
        for (int index = 0; index < sheet.header().size(); index++) {
            String name = sheet.header().get(index);
            if (name != null) {
                columns.add(new SheetColumn(index, name, samples(sheet, index)));
            }
        }
        return new Preview(
                sheet.sheets(),
                sheet.sheet(),
                sheet.headerRow(),
                columns,
                sheet.rows().size());
    }

    @Transactional
    public Result run(long refId, InputStream content, @Nullable String sheetName, Mapping mapping, long userId) {
        AuditActor actor = actors.user(userId);
        actors.apply(actor);
        books.requireLive(refId);
        // The file is read before the others are made to wait: reading a large sheet takes the longest.
        SheetData sheet = reader.read(content, sheetName);
        if (sheet.rows().isEmpty()) {
            throw SbpRefErrors.importRefused("import_no_rows", Map.of("sheet", sheet.sheet()));
        }
        refs.lockWrites();
        Ref ref = books.requireLive(refId);
        checkMapping(sheet, mapping);
        Map<Long, Integer> sources = new LinkedHashMap<>(mapping.columns());
        if (!mapping.newColumns().isEmpty()) {
            sources.putAll(addColumns(ref, sheet, mapping.newColumns(), userId));
            ref = books.requireLive(refId);
        }
        List<Column> columns = refs.columns(refId);
        checkColumns(columns, sources);

        // The number the next row gets when the sheet has no column of codes: a refused row takes none.
        long nextCode =
                mapping.codeColumn() == null ? rows.largestNumberCode(refId).orElse(0L) + 1 : 0;
        int added = 0;
        int refusedCount = 0;
        List<Refused> refused = new ArrayList<>();
        SbpRefRowValidator.Batch batch = validator.batch();
        for (SheetRow row : sheet.rows()) {
            try {
                String code =
                        mapping.codeColumn() == null ? Long.toString(nextCode) : text(row.cell(mapping.codeColumn()));
                RowData data = validator.check(ref, columns, draft(row, code, mapping, columns, sources), null, batch);
                rows.insert(refId, data, actor.name());
                added++;
                nextCode++;
            } catch (ApiException rowRefused) {
                List<FieldErrorItem> reasons = rowRefused.getFieldErrors();
                if (reasons == null || reasons.isEmpty()) {
                    throw rowRefused;
                }
                refusedCount++;
                if (refused.size() < MAX_LISTED) {
                    refused.add(new Refused(row.rowNo(), reasons));
                }
            } catch (DuplicateKeyException sameCodeMeanwhile) {
                // Another person added this code while the sheet was being loaded: nothing of the sheet is kept.
                throw SbpRefErrors.importRefused("import_interrupted", Map.of("row", row.rowNo()));
            }
        }
        if (added > 0) {
            refs.touch(refId, actor.name());
        }
        return new Result(sheet.sheet(), added, refusedCount, refused, books.get(refId));
    }

    private static List<String> samples(SheetData sheet, int index) {
        List<String> samples = new ArrayList<>();
        for (SheetRow row : sheet.rows()) {
            CellText cell = row.cell(index);
            if (cell != null) {
                samples.add(cell.text());
            }
            if (samples.size() == SAMPLE_ROWS) {
                break;
            }
        }
        return samples;
    }

    /** Every index points at a column of the sheet with a header, and no sheet column is used twice. */
    private static void checkMapping(SheetData sheet, Mapping mapping) {
        List<Integer> used = new ArrayList<>();
        if (mapping.codeColumn() != null) {
            used.add(mapping.codeColumn());
        }
        if (mapping.nameColumn() != null) {
            used.add(mapping.nameColumn());
        }
        used.addAll(mapping.columns().values());
        used.addAll(mapping.newColumns());
        Set<Integer> seen = new HashSet<>();
        for (Integer index : used) {
            boolean known = index != null
                    && index >= 0
                    && index < sheet.header().size()
                    && sheet.header().get(index) != null;
            if (!known || !seen.add(index)) {
                throw SbpRefErrors.importRefused("import_mapping_invalid", Map.of());
            }
        }
    }

    /**
     * The own columns the mapping names exist, are visible and are typed by a person — a composite column takes
     * nothing from a sheet; every required column has a source.
     */
    private static void checkColumns(List<Column> columns, Map<Long, Integer> sources) {
        Set<Long> visible = new HashSet<>();
        List<String> missing = new ArrayList<>();
        for (Column c : columns) {
            if (c.hidden() || c.type() == ColType.COMPOSITE) {
                continue;
            }
            visible.add(c.id());
            if (c.required() && !sources.containsKey(c.id())) {
                missing.add("«" + c.name() + "»");
            }
        }
        if (!visible.containsAll(sources.keySet())) {
            throw SbpRefErrors.importRefused("import_mapping_invalid", Map.of());
        }
        if (!missing.isEmpty()) {
            throw SbpRefErrors.importRefused("import_required_unmapped", Map.of("names", String.join(", ", missing)));
        }
    }

    /**
     * Adds a text column to the book for each of the sheet columns, named by its header; the checks of the columns
     * editor apply (a name that is taken refuses the whole load).
     *
     * @return new column of the book -> sheet column
     */
    private Map<Long, Integer> addColumns(Ref ref, SheetData sheet, List<Integer> sheetColumns, long userId) {
        List<ColumnDraft> drafts = new ArrayList<>();
        for (Column c : refs.columns(ref.id())) {
            drafts.add(new ColumnDraft(
                    c.id(),
                    c.name(),
                    c.type().db(),
                    c.textLen(),
                    c.targetRefId(),
                    c.choices(),
                    c.required(),
                    c.hidden(),
                    null,
                    c.parts()));
        }
        Map<String, Integer> byName = new HashMap<>();
        for (Integer index : sheetColumns) {
            String name = String.valueOf(sheet.header().get(index)).strip();
            drafts.add(new ColumnDraft(
                    null, name, ColType.TEXT.db(), NEW_COLUMN_LEN, null, null, false, false, null, null));
            byName.put(name.toLowerCase(Locale.ROOT), index);
        }
        StructureDraft draft =
                new StructureDraft(ref.name(), ref.descr(), ref.codeLen(), ref.codePad(), ref.nameLen(), drafts);
        RefView saved = books.update(ref.id(), ref.lockVersion(), draft, userId);
        Map<Long, Integer> sources = new LinkedHashMap<>();
        for (Column c : saved.columns()) {
            Integer index = c.hidden() ? null : byName.get(c.name().toLowerCase(Locale.ROOT));
            if (index != null) {
                sources.put(c.id(), index);
            }
        }
        return sources;
    }

    private static RowDraft draft(
            SheetRow row, @Nullable String code, Mapping mapping, List<Column> columns, Map<Long, Integer> sources) {
        Map<String, Object> vals = new HashMap<>();
        for (Column c : columns) {
            Integer index = sources.get(c.id());
            CellText cell = index == null ? null : row.cell(index);
            if (cell != null) {
                vals.put(c.key(), value(c, cell));
            }
        }
        String name = mapping.nameColumn() == null ? null : text(row.cell(mapping.nameColumn()));
        return new RowDraft(code, name, vals);
    }

    private static @Nullable String text(@Nullable CellText cell) {
        return cell == null ? null : cell.text();
    }

    /** The cell as the row check expects it: a date as 2026-01-31, yes/no as true/false, the rest as it stands. */
    private static Object value(Column c, CellText cell) {
        if (c.type() == ColType.DATE) {
            return cell.isoDate() != null ? cell.isoDate() : isoOfDotted(cell.text());
        }
        if (c.type() == ColType.BOOL) {
            return YES.contains(cell.text().toLowerCase(Locale.ROOT));
        }
        return cell.text();
    }

    private static Set<String> yesWords() {
        try (InputStream words = SbpRefImportService.class.getResourceAsStream(YES_WORDS)) {
            if (words == null) {
                throw new IllegalStateException("The resource " + YES_WORDS + " is missing");
            }
            Set<String> out = new HashSet<>();
            for (String line : new String(words.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .toList()) {
                String word = line.strip().toLowerCase(Locale.ROOT);
                if (!word.isEmpty() && !word.startsWith("#")) {
                    out.add(word);
                }
            }
            return Set.copyOf(out);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The resource " + YES_WORDS + " cannot be read", unreadable);
        }
    }

    /** 31.01.2026 as 2026-01-31; any other text is left for the row check to refuse. */
    private static String isoOfDotted(String text) {
        Matcher m = DOTTED_DATE.matcher(text);
        if (!m.matches()) {
            return text;
        }
        return "%s-%02d-%02d".formatted(m.group(3), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
    }
}
