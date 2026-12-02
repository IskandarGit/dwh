package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.actor.AuditActorContext;
import com.smartup24.cms.instance.common.web.Revisions;
import com.smartup24.cms.instance.md.service.MdI18nService;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Period;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Refused;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Result;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.TotalCheck;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViewBuilder.Texts;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.CheckView;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.Download;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Above;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Sheet;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Counts;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Finish;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Prepared;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.platform.api.actor.AuditActor;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The last step of loading a data file: the check of its rows and the loading itself. Before the rows are loaded
 * the check reads them from the file; after — from the rows kept, so it stays true to the reference books as they
 * are now.
 */
@Service
public class SbpLoadCheckService {

    /** How many rows that are not loaded the screen shows until a person asks for all. */
    public static final int REJECTED_SHOWN = 200;

    /** How many values that are not in a book the screen lists for a column. */
    public static final int MISSING_SHOWN = 30;

    /** A column none of whose values is in its book is most likely not a link, from this many rows on. */
    public static final int NONE_FOUND_MIN = 20;

    static final int ROW_NUMBERS_SHOWN = 10;
    static final String BLOCKED_ALL_CALC = "all_calc";
    static final String BLOCKED_ALL_HIDDEN = "all_hidden";
    private static final String XLSX_TAIL = ".xlsx";
    private static final String APPLICATION = "smartupcms";
    private static final String APP_VERSION = "1.0";
    private static final int WHY_WIDTH = 80;

    private final SbpLoadRepository loads;
    private final SbpLoadRowRepository rows;
    private final SbpLoadService files;
    private final SbpLoadColumnsService columns;
    private final SbpLoadForms forms;
    private final MdI18nService i18n;
    private final AuditActorContext actors;
    private final TransactionTemplate tx;

    public SbpLoadCheckService(
            SbpLoadRepository loads,
            SbpLoadRowRepository rows,
            SbpLoadService files,
            SbpLoadColumnsService columns,
            SbpLoadForms forms,
            MdI18nService i18n,
            AuditActorContext actors,
            TransactionTemplate tx) {
        this.loads = loads;
        this.rows = rows;
        this.files = files;
        this.columns = columns;
        this.forms = forms;
        this.i18n = i18n;
        this.actors = actors;
        this.tx = tx;
    }

    /** What a load is checked by: its columns, its rows, its cut and cuts. */
    record Subject(
            Load load,
            List<Column> columns,
            List<Row> data,
            List<Cut> cuts,
            int cut,
            SbpBooks books,
            List<Above> above) {

        Result check() {
            return SbpCheck.check(columns, data, cut, load.periodSource(), books);
        }
    }

    /**
     * The check of the rows of a load.
     *
     * @param lang the language the reasons are worded in
     * @param all every row that is not loaded, not the first ones only
     */
    public CheckView check(long id, @Nullable String lang, boolean all) {
        Subject subject = subject(files.require(id), columns.books());
        return SbpCheckViewBuilder.view(subject, subject.check(), texts(lang), all);
    }

    /** The counts of the rows of a loaded load against these books, as the list of loads shows them. */
    Counts counts(Load load, SbpBooks books) {
        Result result = subject(load, books).check();
        TotalCheck total = result.totalCheck();
        String state = "none";
        if (total != null) {
            state = total.cols().isEmpty() ? "empty" : total.bad() > 0 ? "bad" : "ok";
        }
        return new Counts(
                result.read(),
                result.loaded(),
                result.refused().size(),
                state,
                total == null ? 0 : total.cols().size(),
                total == null ? 0 : total.bad());
    }

    /**
     * Sets where the period of the rows comes from: "header", "load" or the letters of a date column. The change is
     * made from the revision the load was read at.
     */
    public CheckView setPeriod(long id, @Nullable String source, long revision, @Nullable String lang, long userId) {
        Subject subject = subject(files.require(id), columns.books());
        String wanted = source == null ? "" : source.strip();
        Period period = SbpCheck.period(SbpCheck.loaded(subject.columns()), null);
        if (period.options().stream().noneMatch(option -> option.source().equals(wanted))) {
            throw SbpLoadErrors.periodInvalid();
        }
        inTransaction(userId, actor -> SbpLoadErrors.saved(loads.period(id, wanted, revision, actor.name())));
        Subject changed = new Subject(
                files.require(id),
                subject.columns(),
                subject.data(),
                subject.cuts(),
                subject.cut(),
                subject.books(),
                subject.above());
        return SbpCheckViewBuilder.view(changed, changed.check(), texts(lang), false);
    }

    /** How many times a file follows the load it is brought for, when that load keeps being replaced. */
    private static final int ORIGIN_TURNS = 50;

    /**
     * Loads the rows: keeps them by the columns that are loaded, with the columns, the cut and the period as they
     * are now, and lets the file go.
     */
    public CheckView load(long id, long revision, @Nullable String lang, long userId) {
        Load load = files.requireDraft(id);
        if (load.revision() != revision) {
            // The rows are loaded by the columns the person saw in the check: not by what another one left since.
            throw Revisions.conflict();
        }
        Subject subject = subject(load, columns.books());
        Result result = subject.check();
        if (result.columns().isEmpty()) {
            throw SbpLoadErrors.nothingToLoad();
        }
        Integer cut = subject.cut() == 0 ? null : subject.cut();
        Period period = result.period();
        inTransaction(userId, actor -> {
            // Two files brought for one load are loaded one after the other: the second waits here, not in a deadlock.
            // The load this file is brought for is locked and the file is read anew, until the two agree: while
            // the file waited, another one may have taken the place of that load (and a third one — of that one),
            // and then this file is brought for the newest of them.
            Load current = load;
            Long locked = null;
            for (int turn = 0; turn < ORIGIN_TURNS; turn++) {
                Long wanted = current.originId();
                if (wanted == null || wanted.equals(locked)) {
                    break;
                }
                loads.lock(wanted);
                locked = wanted;
                current = loads.find(id).orElse(current);
            }
            Load origin = forms.origin(current);
            // The source of the period a person chose in the wizard stays; else the one chosen for the load this
            // file is brought for, when the new columns still have it; else the one the program chooses.
            boolean chosen = load.periodSource() != null && !period.selected().equals(period.byDefault());
            String source = period.selected();
            String inherited = origin != null && origin.periodChosen() ? origin.periodSource() : null;
            if (!chosen
                    && inherited != null
                    && period.options().stream()
                            .anyMatch(option -> option.source().equals(inherited))) {
                source = inherited;
                chosen = true;
            }
            Finish finish = new Finish(
                    subject.columns(),
                    cut,
                    subject.cuts(),
                    source,
                    chosen,
                    origin == null ? null : origin.formNo(),
                    subject.above());
            if (loads.finish(id, finish, revision, actor.name()) == 0) {
                boolean draft = loads.find(id)
                        .map(now -> SbpLoadRepository.STATUS_DRAFT.equals(now.status()))
                        .orElse(false);
                throw draft ? Revisions.conflict() : SbpLoadErrors.alreadyLoaded();
            }
            rows.insert(id, subject.data());
            forms.loaded(load, subject.columns(), subject.above(), origin, subject.books(), actor.name());
        });
        files.dropFile(load, userId);
        return check(id, lang, false);
    }

    /** The rows that are not loaded as an Excel file: the number of the row, the reason, the loaded columns. */
    public Download rejected(long id, @Nullable String lang) {
        Subject subject = subject(files.require(id), columns.books());
        Result result = subject.check();
        if (result.refused().isEmpty()) {
            throw SbpLoadErrors.noRejected();
        }
        Texts texts = texts(lang);
        Map<String, Column> byLetters = SbpCheckViewBuilder.byLetters(result.columns());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Workbook workbook = new Workbook(out, APPLICATION, APP_VERSION);
            Worksheet sheet = workbook.newWorksheet(texts.of("sbp.check.xlsx.sheet"));
            sheet.value(0, 0, texts.of("sbp.check.xlsx.row"));
            sheet.value(0, 1, texts.of("sbp.check.xlsx.why"));
            sheet.width(1, WHY_WIDTH);
            for (int at = 0; at < result.columns().size(); at++) {
                Column column = result.columns().get(at);
                sheet.value(0, at + 2, column.letters() + " " + column.name());
            }
            sheet.range(0, 0, 0, result.columns().size() + 1).style().bold().set();
            int line = 1;
            for (Refused refused : result.refused()) {
                sheet.value(line, 0, refused.row().rowNo());
                sheet.value(line, 1, texts.reject(refused.why(), byLetters, subject.books()));
                @Nullable Cell[] cells = refused.row().cells;
                for (int at = 0; at < cells.length; at++) {
                    Cell cell = cells[at];
                    if (cell == null) {
                        continue;
                    }
                    if (SbpText.isNum(cell)) {
                        sheet.value(line, at + 2, SbpText.toNum(cell));
                    } else {
                        sheet.value(line, at + 2, cell.text());
                    }
                }
                line++;
            }
            workbook.finish();
        } catch (IOException failure) {
            throw new UncheckedIOException("The list of the rows that are not loaded cannot be written", failure);
        }
        String name = subject.load().fileName();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(XLSX_TAIL)) {
            name = name.substring(0, name.length() - XLSX_TAIL.length());
        }
        return new Download(texts.fill("sbp.check.xlsx.file", Map.of("file", name)) + XLSX_TAIL, out.toByteArray());
    }

    private Subject subject(Load load, SbpBooks books) {
        if (!load.draft()) {
            List<Column> stored = load.columns() == null ? List.of() : load.columns();
            List<Cut> cuts = load.cuts() == null ? List.of() : load.cuts();
            int cut = load.cut() == null ? 0 : load.cut();
            List<Above> above = load.above() == null ? List.of() : load.above();
            return new Subject(load, stored, rows.rows(load.id()), cuts, cut, books, above);
        }
        return files.withFile(load, file -> {
            Sheet sheet = columns.sheet(load, file);
            List<Column> known = columns.known(load, sheet, books);
            Prepared prepared = SbpTotals.prepare(known, sheet);
            int cuts = prepared.cuts().size();
            int chosen = load.cut() == null ? 1 : load.cut();
            int cut = cuts == 0 ? 0 : Math.min(Math.max(1, chosen), cuts);
            return new Subject(load, known, prepared.data(), prepared.cuts(), cut, books, sheet.above());
        });
    }

    private Texts texts(@Nullable String lang) {
        Map<String, String> dictionary = i18n.effectiveDictionary(lang == null ? "" : lang);
        return new Texts(key -> dictionary.getOrDefault(key, key));
    }

    private void inTransaction(long userId, java.util.function.Consumer<AuditActor> write) {
        tx.executeWithoutResult(status -> {
            AuditActor actor = actors.user(userId);
            actors.apply(actor);
            write.accept(actor);
        });
    }
}
