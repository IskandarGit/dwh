package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpBookParts.Book;
import com.smartup24.cms.instance.sbp.loads.SbpBookParts.BookRole;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.EmptyField;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.LinkStat;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Missing;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Refused;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Reject;
import com.smartup24.cms.instance.sbp.loads.SbpCheck.Result;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.CalcColumn;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.CheckView;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.EmptyFieldView;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.KeyValue;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.LinkView;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.Problem;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.RejectedRow;
import com.smartup24.cms.instance.sbp.loads.SbpCheckViews.SumView;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Target;
import com.smartup24.cms.instance.sbp.loads.SbpLoadCheckService.Subject;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Total;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** Puts the answer of a check together: the counts, the links, the keys of the file and the problems in words. */
public final class SbpCheckViewBuilder {

    private SbpCheckViewBuilder() {}

    static CheckView view(Subject subject, Result result, Texts texts, boolean all) {
        Load load = subject.load();
        List<Column> loaded = result.columns();
        Map<String, Column> byLetters = byLetters(loaded);
        String blocked = null;
        if (loaded.isEmpty()) {
            boolean anyShown = subject.columns().stream().anyMatch(column -> !column.hidden());
            blocked = anyShown ? SbpLoadCheckService.BLOCKED_ALL_CALC : SbpLoadCheckService.BLOCKED_ALL_HIDDEN;
        }
        List<RejectedRow> rejected = new ArrayList<>();
        List<Refused> shown = all || result.refused().size() <= SbpLoadCheckService.REJECTED_SHOWN
                ? result.refused()
                : result.refused().subList(0, SbpLoadCheckService.REJECTED_SHOWN);
        for (Refused refused : shown) {
            Reject why = refused.why();
            rejected.add(new RejectedRow(
                    refused.row().rowNo(),
                    why.why(),
                    why.col(),
                    texts.reject(why, byLetters, subject.books()),
                    keys(loaded, refused)));
        }
        Map<String, String> names = new LinkedHashMap<>();
        loaded.forEach(column -> names.put(column.letters(), column.name()));
        List<CalcColumn> calc = subject.columns().stream()
                .filter(column -> !column.hidden() && column.role().equals(SbpColumns.ROLE_CALC))
                .map(column -> new CalcColumn(column.letters(), column.name(), column.formula()))
                .toList();
        return new CheckView(
                load.id(),
                load.revision(),
                load.status(),
                load.fileName(),
                load.sheet(),
                blocked,
                result.read(),
                result.loaded(),
                result.refused().size(),
                rejected,
                links(result, byLetters, subject.books()),
                problems(result, byLetters),
                totals(result),
                calc,
                subject.cuts(),
                subject.cut(),
                result.otherCuts(),
                result.totalCheck(),
                result.period(),
                SbpColumnsViewBuilder.conflicts(subject.columns(), subject.books()),
                names,
                emptyFields(result, subject.books()),
                result.spareRows(),
                sums(result, names));
    }

    /** The rows of totals the file has, with why each is one. */
    private static List<Total> totals(Result result) {
        List<Total> totals = new ArrayList<>();
        for (Row row : result.totals()) {
            if (row.why != null) {
                totals.add(new Total(row.rowNo, row.why));
            }
        }
        return totals;
    }

    /** The sums of the number columns, each under the name of its column. */
    private static List<SumView> sums(Result result, Map<String, String> names) {
        return result.sums().stream()
                .map(sum -> new SumView(sum.col(), names.getOrDefault(sum.col(), ""), sum.sum(), sum.loaded()))
                .toList();
    }

    /** The fields some loaded rows have no value for, under the names reports know them by. */
    static List<EmptyFieldView> emptyFields(Result result, SbpBooks books) {
        List<EmptyFieldView> fields = new ArrayList<>();
        for (EmptyField field : result.emptyFields()) {
            fields.add(new EmptyFieldView(fieldName(field.role(), books), field.rows()));
        }
        return fields;
    }

    /** The name of the field of reports a role of a link is: the name given to it, else the name its book goes by. */
    static String fieldName(String role, SbpBooks books) {
        Target target = Target.of(role);
        Book book = target == null ? null : books.book(target.bookId());
        if (book == null) {
            return "";
        }
        if (target.roleId() != 0) {
            for (Book member : books.family(book)) {
                for (BookRole one : member.roles()) {
                    if (one.id() == target.roleId()) {
                        return one.name();
                    }
                }
            }
        }
        return SbpBooks.fieldName(book);
    }

    static Map<String, Column> byLetters(List<Column> columns) {
        Map<String, Column> byLetters = new LinkedHashMap<>();
        for (Column column : columns) {
            byLetters.put(column.letters(), column);
        }
        return byLetters;
    }

    /** The cells a row is told apart by: the link columns, their spare columns, the column of the reason. */
    static List<KeyValue> keys(List<Column> loaded, Refused refused) {
        List<KeyValue> keys = new ArrayList<>();
        for (int at = 0; at < loaded.size(); at++) {
            Column column = loaded.get(at);
            String letters = column.letters();
            boolean spare = loaded.stream().anyMatch(other -> other.spare().equals(letters));
            if (column.link() || letters.equals(refused.why().col()) || spare) {
                Cell cell = refused.row().cells[at];
                keys.add(new KeyValue(letters, cell == null ? null : cell.text()));
            }
        }
        return keys;
    }

    static List<LinkView> links(Result result, Map<String, Column> byLetters, SbpBooks books) {
        List<LinkView> links = new ArrayList<>();
        for (LinkStat stat : result.links()) {
            if (stat.missing().isEmpty()) {
                continue;
            }
            Column column = byLetters.get(stat.col());
            Book book = stat.bookId() == null ? null : books.book(stat.bookId());
            int missingRows = stat.missing().stream().mapToInt(Missing::rows).sum();
            List<Missing> first = stat.missing().size() <= SbpLoadCheckService.MISSING_SHOWN
                    ? stat.missing()
                    : List.copyOf(stat.missing().subList(0, SbpLoadCheckService.MISSING_SHOWN));
            links.add(new LinkView(
                    stat.col(),
                    column == null ? "" : column.name(),
                    column != null && SbpColumns.BY_NAME.equals(column.by()) ? SbpColumns.BY_NAME : SbpColumns.BY_CODE,
                    kindName(column, book),
                    stat.bookId(),
                    book == null ? null : book.name(),
                    stat.found(),
                    stat.byName(),
                    stat.empty(),
                    stat.missing().size(),
                    missingRows,
                    stat.found() == 0 && missingRows >= SbpLoadCheckService.NONE_FOUND_MIN,
                    first));
        }
        return links;
    }

    /** The name of the kind of code the values of a link are written in; null — the own code of its book. */
    static @Nullable String kindName(@Nullable Column column, @Nullable Book book) {
        String kind = column == null ? null : column.kind();
        if (kind == null || book == null || SbpColumns.BY_NAME.equals(column.by())) {
            return null;
        }
        return SbpBookNames.kinds(book).stream()
                .filter(col -> col.key().equals(kind))
                .map(SbpBookParts.BookCol::name)
                .findFirst()
                .orElse(null);
    }

    /** The rows that are not loaded for a reason other than a value not found, by the reason and the column. */
    static List<Problem> problems(Result result, Map<String, Column> byLetters) {
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        for (String why : SbpCheck.WHYS) {
            if (why.equals(SbpCheck.WHY_NOT_FOUND)) {
                continue;
            }
            for (Refused refused : result.refused()) {
                if (refused.why().why().equals(why)) {
                    groups.computeIfAbsent(why + ":" + refused.why().col(), key -> new ArrayList<>())
                            .add(refused.row().rowNo());
                }
            }
        }
        List<Problem> problems = new ArrayList<>();
        groups.forEach((key, rowNos) -> {
            int split = key.indexOf(':');
            String letters = key.substring(split + 1);
            Column column = byLetters.get(letters);
            problems.add(new Problem(
                    key.substring(0, split),
                    letters,
                    column == null ? "" : column.name(),
                    column == null ? "" : column.spare(),
                    rowNos.size(),
                    List.copyOf(rowNos.subList(0, Math.min(rowNos.size(), SbpLoadCheckService.ROW_NUMBERS_SHOWN)))));
        });
        return problems;
    }

    /** The reasons in words, in the language of the reader. */
    record Texts(Function<String, String> dictionary) {

        String of(String key) {
            return dictionary.apply(key);
        }

        String fill(String key, Map<String, Object> args) {
            String text = of(key);
            for (Map.Entry<String, Object> arg : args.entrySet()) {
                text = text.replace("{" + arg.getKey() + "}", String.valueOf(arg.getValue()));
            }
            return text;
        }

        private String column(@Nullable Column column, String letters) {
            return fill("sbp.check.col", Map.of("letters", letters, "name", column == null ? "" : column.name()));
        }

        String reject(Reject reject, Map<String, Column> byLetters, SbpBooks books) {
            Column column = byLetters.get(reject.col());
            String col = column(column, reject.col());
            String via = reject.via() == null ? null : column(byLetters.get(reject.via()), reject.via());
            String code = reject.code() == null ? "" : reject.code();
            return switch (reject.why()) {
                case SbpCheck.WHY_EMPTY_KEY ->
                    via == null
                            ? fill("sbp.check.reject.empty_key", Map.of("col", col))
                            : fill("sbp.check.reject.empty_key_spare", Map.of("col", col, "via", via));
                case SbpCheck.WHY_NOT_NUMBER -> fill("sbp.check.reject.not_number", Map.of("code", code, "col", col));
                case SbpCheck.WHY_NOT_DATE -> fill("sbp.check.reject.not_date", Map.of("code", code, "col", col));
                case SbpCheck.WHY_NO_PERIOD -> fill("sbp.check.reject.no_period", Map.of("col", col));
                default -> notFound(reject, column, col, via, code, books);
            };
        }

        private String notFound(
                Reject reject, @Nullable Column column, String col, @Nullable String via, String code, SbpBooks books) {
            Book book = reject.bookId() == null ? null : books.book(reject.bookId());
            boolean byName = column != null && SbpColumns.BY_NAME.equals(column.by());
            String where =
                    via == null ? col : fill("sbp.check.reject.spare_of", Map.of("via", via, "letters", reject.col()));
            String bookName = book == null ? "?" : book.name();
            // A value of a spare column is looked for as the spare column says, and the reason says how.
            String text = via != null && column != null
                    ? fill(
                            "sbp.check.reject.not_found_spare",
                            Map.of("code", code, "book", bookName, "by", spareBy(column, book), "where", where))
                    : fill(
                            byName ? "sbp.check.reject.not_found_name" : "sbp.check.reject.not_found_code",
                            Map.of("code", code, "book", bookName, "where", where));
            String note = null;
            if (reject.lostZero()) {
                note = of("sbp.check.reject.lost_zero");
            } else if (reject.tooLong() && book != null) {
                note = fill("sbp.check.reject.too_long", Map.of("len", code.length(), "max", book.codeLen()));
            }
            return note == null ? text : fill("sbp.check.reject.with_note", Map.of("text", text, "note", note));
        }

        /** The field of the book a spare value is looked for by, in words: "by the code", "by the name". */
        private String spareBy(Column column, @Nullable Book book) {
            String by = column.fbBy();
            if (by == null || by.equals(SbpColumns.SPARE_BY_ANY)) {
                return of("sbp.cols.spare_by.any");
            }
            if (by.equals(SbpColumns.BY_NAME)) {
                return of("sbp.cols.spare_by.name");
            }
            List<SbpBookParts.BookCol> kinds = book == null ? List.of() : SbpBookNames.kinds(book);
            if (by.startsWith(SbpColumns.SPARE_BY_KIND)) {
                String key = by.substring(SbpColumns.SPARE_BY_KIND.length());
                String name = kinds.stream()
                        .filter(kind -> kind.key().equals(key))
                        .map(SbpBookParts.BookCol::name)
                        .findFirst()
                        .orElse(key);
                return fill("sbp.cols.spare_by.kind", Map.of("name", name));
            }
            return of(kinds.isEmpty() ? "sbp.cols.spare_by.code" : "sbp.cols.spare_by.code_own");
        }
    }
}
