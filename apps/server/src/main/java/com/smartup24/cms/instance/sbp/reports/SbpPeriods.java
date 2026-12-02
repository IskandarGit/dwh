package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Above;
import com.smartup24.cms.instance.sbp.loads.SbpMeasures;
import com.smartup24.cms.instance.sbp.loads.SbpReportBridge;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** The period of an entry: the year, the quarter and the month read from a date, from a header and from the name of a file. */
final class SbpPeriods {

    private SbpPeriods() {}

    /** The year of a plan: from the name of the file, else from the cells above the header, else of the loading. */
    static int yearOf(Source source, ZoneId zone) {
        Integer named = yearOf(source.load().fileName());
        if (named != null) {
            return named;
        }
        List<Above> above = source.load().above();
        if (above != null) {
            named = yearOf(above.stream().map(Above::text).collect(Collectors.joining(" ")));
            if (named != null) {
                return named;
            }
        }
        return SbpLenta.when(source).atZone(zone).getYear();
    }

    static @Nullable Integer yearOf(String text) {
        Matcher year = SbpLenta.YEAR.matcher(text);
        return year.find() ? Integer.valueOf(year.group(2)) : null;
    }

    /** The month a floor names, from 1; null — none, or two at once ("January–June"). */
    static @Nullable Integer monthOf(String floor) {
        return SbpMeasures.monthOf(floor);
    }

    static @Nullable Integer quarterOf(String floor) {
        return SbpMeasures.quarterOf(floor);
    }

    /**
     * The period a column is of by the floors of its header: a month or a quarter; the year — from the header, else
     * the year of the load. Two different months in one header name no period.
     */
    static @Nullable Period headerPeriod(String columnName, int year) {
        Integer named = null;
        Integer month = null;
        Integer quarter = null;
        for (String floor : SbpReportBridge.floors(columnName)) {
            String text = SbpReportBridge.lower(floor);
            Integer floorYear = yearOf(text);
            if (floorYear != null) {
                named = floorYear;
            }
            Integer floorMonth = monthOf(text);
            Integer floorQuarter = quarterOf(text);
            if (floorMonth != null) {
                if (month != null && !month.equals(floorMonth)) {
                    return null;
                }
                month = floorMonth;
            } else if (floorQuarter != null) {
                quarter = floorQuarter;
            }
        }
        if (month == null && quarter == null) {
            return null;
        }
        int of = named == null ? year : named;
        return month != null ? new Period(of, month, 0) : new Period(of, 0, quarter);
    }

    /** "Number of loans" and "number of loans" of two files are one measure: the first spelling met names it. */
    static String canonName(Map<String, String> canon, String name) {
        return canon.computeIfAbsent(SbpMeasures.key(name), missing -> name);
    }

    /** The month of a value of a date column: a date, a day number of Excel, a text date, a month number. */
    static @Nullable Period toPeriod(Cell cell, int year) {
        String text = cell.text();
        if (cell.number()) {
            Matcher day = SbpLenta.DAY.matcher(text);
            if (day.matches()) {
                return month(Integer.parseInt(day.group(3)), Integer.parseInt(day.group(2)));
            }
            double number = Double.parseDouble(text);
            if (number == Math.rint(number) && number >= 1 && number <= SbpLenta.MONTHS_IN_YEAR) {
                return new Period(year, (int) number, 0);
            }
            if (number > SbpLenta.MONTHS_IN_YEAR && number < SbpLenta.LAST_EXCEL_DAY) {
                long millis = Math.round((number - SbpLenta.EXCEL_EPOCH_DAY) * SbpLenta.MILLIS_IN_DAY);
                ZonedDateTime date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC);
                return new Period(date.getYear(), date.getMonthValue(), 0);
            }
            return null;
        }
        String stripped = text.strip();
        Matcher day = SbpLenta.DAY_TEXT.matcher(stripped);
        if (day.find()) {
            return month(Integer.parseInt(day.group(3)), Integer.parseInt(day.group(2)));
        }
        Matcher month = SbpLenta.MONTH_TEXT.matcher(stripped);
        return month.find() ? month(Integer.parseInt(month.group(1)), Integer.parseInt(month.group(2))) : null;
    }

    static @Nullable Period month(int year, int month) {
        return month >= 1 && month <= SbpLenta.MONTHS_IN_YEAR ? new Period(year, month, 0) : null;
    }

    static String pad2(int number) {
        return number < 10 ? "0" + number : String.valueOf(number);
    }
}
