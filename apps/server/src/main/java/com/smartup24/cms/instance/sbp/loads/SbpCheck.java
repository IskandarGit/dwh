package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpCheckRun.Context;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The check of the rows of a load. A row is either loaded whole or not loaded at all, with the reason — the first
 * one in the order of the columns: a code that is not in its reference book (after the spare column "if empty"), an
 * empty code, a text where a number is due, a text where a date is due, no date in the column of the period. The
 * rows of totals and the rows of the other cuts are not loaded either and are counted apart. Nothing of the answer
 * is kept: it is told anew every time, so a code added to a book lets its rows in.
 */
public final class SbpCheck {

    public static final String WHY_EMPTY_KEY = "empty_key";
    public static final String WHY_NOT_FOUND = "not_found";
    public static final String WHY_NOT_NUMBER = "not_number";
    public static final String WHY_NOT_DATE = "not_date";
    public static final String WHY_NO_PERIOD = "no_period";

    /** The reasons in the order the screen lists them. */
    public static final List<String> WHYS =
            List.of(WHY_EMPTY_KEY, WHY_NOT_FOUND, WHY_NOT_NUMBER, WHY_NOT_DATE, WHY_NO_PERIOD);

    /** The period is told by the months in the header. */
    public static final String PERIOD_HEADER = "header";

    /** The period is the day the rows were loaded. */
    public static final String PERIOD_LOAD = "load";

    static final double TOLERANCE = 1;
    private static final double LAST_EXCEL_DAY = 2958466;
    private static final int MONTHS_IN_YEAR = 12;
    private static final Pattern DAY = Pattern.compile("\\d{2}\\.\\d{2}\\.\\d{4}");
    private static final Pattern DAY_TEXT = Pattern.compile("^(\\d{2}\\.\\d{2}\\.\\d{4}|\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern QUARTER = SbpText.pattern("quarter", true);
    private static final List<Pattern> MONTHS = months();

    private SbpCheck() {}

    /**
     * Why a row is not loaded.
     *
     * @param col the letters of the column the reason is in
     * @param via the letters of the spare column the value was taken from, when the cell of {@code col} is empty
     * @param code the value that did not fit
     * @param bookId the book the value was looked for in
     * @param lostZero the book has this code with zeros in front
     * @param tooLong the code is longer than the book lets a code be
     */
    public record Reject(
            String why,
            String col,
            @Nullable String via,
            @Nullable String code,
            @Nullable Long bookId,
            boolean lostZero,
            boolean tooLong) {}

    /** A row that is not loaded, with the reason. */
    public record Refused(Row row, Reject why) {}

    /**
     * A value of a link column that is not in its book, and in how many rows it stands.
     *
     * @param via the letters of the spare column the value stands in; null — in the column of the link itself
     */
    public record Missing(
            String code,
            int rows,
            boolean lostZero,
            @Nullable String via) {

        /** A value that stands in the column of the link itself. */
        public Missing(String code, int rows, boolean lostZero) {
            this(code, rows, lostZero, null);
        }
    }

    /**
     * A link column over all the rows of data: the count for "add to the book".
     *
     * @param found in how many rows the value is in the book
     * @param byName of them, found by name
     * @param empty in how many rows the cell, and the spare one, is empty
     * @param missing the values that are not in the book, the most frequent first
     */
    public record LinkStat(
            String col, @Nullable Long bookId, int found, int byName, int empty, List<Missing> missing) {}

    /**
     * A field of reports some of the loaded rows have no value for: reports show them in the row "(empty)".
     *
     * @param role the role of the columns of the field: the book and the name they point at it under
     * @param rows in how many loaded rows every column of the field, and its spare column, is empty
     */
    public record EmptyField(String role, int rows) {}

    /**
     * A number column against the total of the file.
     *
     * @param file the number in the row of totals
     * @param sum the sum over all the rows of data, loaded and not
     * @param loaded the sum over the rows that are loaded
     * @param rejected the sum over the rows that are not
     */
    public record TotalCol(String col, double file, double sum, double loaded, double rejected, boolean ok) {}

    /**
     * A number column over the rows of data: what the rows left out cost.
     *
     * @param sum the sum over all the rows of data, loaded and not, as the file writes the numbers
     * @param loaded the sum over the rows that are loaded
     */
    public record SumCol(String col, double sum, double loaded) {}

    /**
     * The first row of totals of the file against the sums of the rows of data.
     *
     * @param rowNo the number of that row
     * @param bad in how many columns the sum differs from the total
     */
    public record TotalCheck(int rowNo, List<TotalCol> cols, int bad) {}

    /** A way to tell the period; {@code name} — the name of the date column, for a column. */
    public record PeriodOption(String source, @Nullable String name) {}

    /**
     * @param selected the way in force: the chosen one when it is still there, else the one the program chooses
     * @param byDefault the way the program chooses
     */
    public record Period(List<PeriodOption> options, String selected, String byDefault) {}

    /**
     * @param columns the columns that are loaded, in the order of the cells of a row
     * @param read how many rows under the header hold anything
     * @param loaded how many of them are loaded
     * @param totals the rows of totals of the loaded cut
     * @param otherCuts how many rows lie in the other cuts
     * @param emptyFields the fields of reports some loaded rows have no value for
     * @param spareRows in how many loaded rows a value came from a spare column
     * @param sums the number columns: the sum of all the rows of data and of the loaded ones
     */
    public record Result(
            List<Column> columns,
            int read,
            int loaded,
            List<Refused> refused,
            List<LinkStat> links,
            List<Row> totals,
            @Nullable TotalCheck totalCheck,
            int otherCuts,
            Period period,
            List<EmptyField> emptyFields,
            int spareRows,
            List<SumCol> sums) {}

    /** The columns that are loaded: not hidden and not worked out by the file itself. */
    public static List<Column> loaded(List<Column> columns) {
        return columns.stream()
                .filter(column -> !column.hidden() && !column.role().equals(SbpColumns.ROLE_CALC))
                .toList();
    }

    /**
     * The ways to tell the period of the columns that are loaded: the months of the header when the header of the
     * file names one over a number column (the name a person gave the column does not count), every date column, the
     * day of loading.
     */
    public static Period period(List<Column> loaded, @Nullable String chosen) {
        List<PeriodOption> options = new ArrayList<>();
        boolean byHeader = false;
        for (Column column : loaded) {
            byHeader |= column.role().equals(SbpColumns.ROLE_NUM) && headerNamesPeriod(column.fileName());
        }
        if (byHeader) {
            options.add(new PeriodOption(PERIOD_HEADER, null));
        }
        String firstDate = null;
        for (Column column : loaded) {
            if (column.role().equals(SbpColumns.ROLE_DATE)) {
                options.add(new PeriodOption(column.letters(), column.name()));
                firstDate = firstDate == null ? column.letters() : firstDate;
            }
        }
        options.add(new PeriodOption(PERIOD_LOAD, null));
        String byDefault = byHeader ? PERIOD_HEADER : firstDate == null ? PERIOD_LOAD : firstDate;
        boolean known = chosen != null
                && options.stream().anyMatch(option -> option.source().equals(chosen));
        return new Period(options, known ? chosen : byDefault, byDefault);
    }

    /**
     * Checks the rows.
     *
     * @param columns all the columns of the load
     * @param data the rows under the header, their cells by the columns that are loaded
     * @param cut the cut that is loaded, from 1; 0 — the sheet has no cuts
     * @param periodSource the chosen way to tell the period; null — as the program chooses
     */
    public static Result check(
            List<Column> columns, List<Row> data, int cut, @Nullable String periodSource, SbpBooks books) {
        List<Column> loaded = loaded(columns);
        Period period = period(loaded, periodSource);
        Context context = new Context(loaded, period.selected(), books);
        int size = loaded.size();
        double[] sumsAll = new double[size];
        double[] sumsLoaded = new double[size];
        double[] sumsRefused = new double[size];
        List<Row> totals = new ArrayList<>();
        List<Refused> refused = new ArrayList<>();
        int otherCuts = 0;
        int loadedRows = 0;
        for (Row row : data) {
            if (cut != 0 && row.cut != cut) {
                otherCuts++;
                continue;
            }
            if (row.total) {
                totals.add(row);
                continue;
            }
            context.add(sumsAll, row);
            context.count(row);
            Reject reject = context.reject(row);
            if (reject != null) {
                refused.add(new Refused(row, reject));
                context.add(sumsRefused, row);
                continue;
            }
            loadedRows++;
            context.countLoaded(row);
            context.add(sumsLoaded, row);
        }
        TotalCheck totalCheck =
                totals.isEmpty() ? null : context.totalCheck(totals.getFirst(), sumsAll, sumsLoaded, sumsRefused);
        return new Result(
                loaded,
                data.size(),
                loadedRows,
                refused,
                context.stats(),
                totals,
                totalCheck,
                otherCuts,
                period,
                context.emptyFields(),
                context.spareRows(),
                context.sums(sumsAll, sumsLoaded));
    }

    /** A header names a month or a quarter on one of its floors, and not two different months. */
    static boolean headerNamesPeriod(String name) {
        int month = 0;
        boolean quarter = false;
        for (String floor : SbpText.floors(name)) {
            String text = SbpText.lower(floor);
            int named = monthOf(text);
            if (named != 0) {
                if (month != 0 && month != named) {
                    return false;
                }
                month = named;
            } else if (QUARTER.matcher(text).find()) {
                quarter = true;
            }
        }
        return month != 0 || quarter;
    }

    /** The month a floor names, from 1; 0 — none, or two at once ("January–June"). */
    private static int monthOf(String floor) {
        int found = 0;
        for (int month = 0; month < MONTHS.size(); month++) {
            if (MONTHS.get(month).matcher(floor).find()) {
                if (found != 0) {
                    return 0;
                }
                found = month + 1;
            }
        }
        return found;
    }

    /** A cell reads as a date: a date, a number Excel counts days by, a text that starts as a date. */
    static boolean isDateLike(Cell cell) {
        if (!cell.number()) {
            return DAY_TEXT.matcher(cell.text()).find();
        }
        if (DAY.matcher(cell.text()).matches()) {
            return true;
        }
        double number = Double.parseDouble(cell.text());
        return number > 0 && number < LAST_EXCEL_DAY;
    }

    private static List<Pattern> months() {
        List<Pattern> months = new ArrayList<>();
        for (int month = 1; month <= MONTHS_IN_YEAR; month++) {
            months.add(SbpText.pattern("month." + month, false));
        }
        return List.copyOf(months);
    }
}
