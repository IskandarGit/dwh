package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The measure a column of numbers, or of numbers of documents, counts in reports. The header names it: the lowest
 * floor that is neither a period nor "of which". Two files may call one measure by different words, so a person may
 * choose for a column a measure the loaded files already have: the chosen name then stands in place of the one of
 * the header. Names that differ only by case and spaces are one measure.
 */
public final class SbpMeasures {

    private static final int MONTHS_IN_YEAR = 12;
    private static final Pattern QUARTER = SbpText.pattern("quarter", true);
    private static final List<Pattern> MONTHS = months();
    private static final Pattern OF_WHICH = ofWhich();
    private static final Map<String, Integer> ROMAN = Map.of("i", 1, "ii", 2, "iii", 3, "iv", 4);
    private static final Map<String, String> WORDS = words();

    private SbpMeasures() {}

    /**
     * A measure the files have.
     *
     * @param id it counts the different numbers of documents, not a sum of numbers
     */
    public record Known(String name, boolean id) {}

    /**
     * A measure of a sheet: its loaded columns whose header names one measure.
     *
     * @param letters the letters of the first of these columns
     * @param header the measure the header names
     * @param name the measure the columns count in: the one of the header until a person chooses another
     * @param id it counts the different numbers of documents, not a sum of numbers
     * @param columns how many columns the measure has
     * @param alone no other loaded file has this measure, though they have measures of this kind: reports show its
     *     numbers apart from theirs
     */
    public record MeasureLine(String letters, String header, String name, boolean id, int columns, boolean alone) {}

    /**
     * The measures of the columns of a sheet, in the order of the columns.
     *
     * @param elsewhere the measures the other loaded files have
     */
    public static List<MeasureLine> lines(List<Column> columns, List<Known> elsewhere) {
        Map<String, MeasureLine> lines = new LinkedHashMap<>();
        for (Column column : columns) {
            if (!measured(column)) {
                continue;
            }
            boolean id = column.role().equals(SbpColumns.ROLE_ID);
            String header = named(column.name(), column.fileName(), column.role());
            String name = name(column);
            String key = key(name);
            boolean kindMet = elsewhere.stream().anyMatch(one -> one.id() == id);
            boolean met = elsewhere.stream()
                    .anyMatch(one -> one.id() == id && key(one.name()).equals(key));
            lines.merge(
                    id + "|" + key(header),
                    new MeasureLine(column.letters(), header, name, id, 1, kindMet && !met),
                    (first, next) -> new MeasureLine(
                            first.letters(),
                            first.header(),
                            first.name(),
                            first.id(),
                            first.columns() + 1,
                            first.alone()));
        }
        return List.copyOf(lines.values());
    }

    /** Whether the column gives reports a measure: a loaded column of numbers or of numbers of documents. */
    public static boolean measured(Column column) {
        return !column.hidden() && measuredRole(column.role());
    }

    static boolean measuredRole(String role) {
        return role.equals(SbpColumns.ROLE_NUM) || role.equals(SbpColumns.ROLE_ID);
    }

    /** The measure of a column: the one a person chose, else the one its name names. */
    public static String name(Column column) {
        return name(column.measure(), column.name(), column.fileName(), column.role());
    }

    static String name(@Nullable String chosen, String columnName, String fileName, String role) {
        return chosen == null || chosen.isBlank() ? named(columnName, fileName, role) : chosen;
    }

    /**
     * The measure the name of a column names: its lowest floor that is neither a period nor "of which". A name a
     * person gave the column in place of its header, all of whose floors name a period ("Issued in January"), is the
     * measure as it is: two such columns are two measures, not one nameless "number".
     */
    public static String named(String columnName, String fileName, String role) {
        String lowest = lowestFloor(columnName);
        if (lowest != null) {
            return lowest;
        }
        String whole = SbpText.trim(columnName);
        return columnName.equals(fileName) || whole.isEmpty() ? generic(role) : whole;
    }

    /** The measure the header names: its lowest floor that is neither a period nor "of which". */
    public static String headerName(String columnName, String role) {
        String lowest = lowestFloor(columnName);
        return lowest == null ? generic(role) : lowest;
    }

    /** The header without its floors that name a period: what the headers of one column of every month share. */
    static String withoutPeriod(String header) {
        List<String> kept = new ArrayList<>();
        for (String floor : SbpText.floors(header)) {
            String trimmed = SbpText.trim(floor);
            if (!trimmed.isEmpty() && !periodFloor(trimmed)) {
                kept.add(trimmed);
            }
        }
        return String.join(SbpText.FLOOR_SEPARATOR, kept);
    }

    private static @Nullable String lowestFloor(String columnName) {
        List<String> floors = new ArrayList<>();
        for (String floor : SbpText.floors(columnName)) {
            String trimmed = SbpText.trim(floor);
            if (!trimmed.isEmpty()) {
                floors.add(trimmed);
            }
        }
        for (int at = floors.size() - 1; at >= 0; at--) {
            String floor = floors.get(at);
            if (periodFloor(floor) || OF_WHICH.matcher(SbpText.lower(floor)).find()) {
                continue;
            }
            return floor;
        }
        return null;
    }

    private static String generic(String role) {
        return WORDS.getOrDefault("measure." + role, role);
    }

    /** What two spellings of one measure share: "Number of loans" and "number  of loans" are one measure. */
    public static String key(String name) {
        return SbpText.trim(SbpText.lower(name).replaceAll("\\s+", " "));
    }

    /**
     * The measures of the columns of several loads, each once: the first spelling met names it. A sum and a count
     * of documents under one name are two measures.
     */
    public static List<Known> known(List<List<Column>> loads) {
        List<Known> known = new ArrayList<>();
        Set<String> met = new HashSet<>();
        for (List<Column> columns : loads) {
            for (Column column : columns) {
                if (!measured(column)) {
                    continue;
                }
                boolean id = column.role().equals(SbpColumns.ROLE_ID);
                String name = name(column);
                if (met.add(id + "|" + key(name))) {
                    known.add(new Known(name, id));
                }
            }
        }
        return known;
    }

    /** The month a floor names, from 1; null — none, or two at once ("January–June"). */
    public static @Nullable Integer monthOf(String floor) {
        Integer found = null;
        for (int month = 0; month < MONTHS.size(); month++) {
            if (MONTHS.get(month).matcher(floor).find()) {
                if (found != null) {
                    return null;
                }
                found = month + 1;
            }
        }
        return found;
    }

    /** The quarter a floor names, from 1; null — none. */
    public static @Nullable Integer quarterOf(String floor) {
        Matcher quarter = QUARTER.matcher(floor);
        if (!quarter.find()) {
            return null;
        }
        String sign = SbpText.lower(quarter.group(2));
        Integer roman = ROMAN.get(sign);
        if (roman != null) {
            return roman;
        }
        int number = Integer.parseInt(sign);
        return number == 0 ? null : number;
    }

    private static boolean periodFloor(String floor) {
        String text = SbpText.lower(floor);
        if (quarterOf(text) != null) {
            return true;
        }
        for (Pattern month : MONTHS) {
            if (month.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    private static List<Pattern> months() {
        List<Pattern> months = new ArrayList<>();
        for (int month = 1; month <= MONTHS_IN_YEAR; month++) {
            months.add(SbpText.pattern("month." + month, false));
        }
        return List.copyOf(months);
    }

    private static Pattern ofWhich() {
        String words = SbpSheet.resourceLines("/sbp/of-which-words.txt").stream()
                .map(word -> Pattern.quote(SbpText.lower(word)))
                .collect(Collectors.joining("|"));
        return Pattern.compile("^(" + words + ")(?!\\p{L})");
    }

    /** The words of {@code report-words.txt}: a line is {@code key=value}. */
    private static Map<String, String> words() {
        Map<String, String> words = new HashMap<>();
        for (String line : SbpSheet.resourceLines("/sbp/report-words.txt")) {
            int split = line.indexOf('=');
            if (split < 1) {
                throw new IllegalStateException("A line of report-words.txt is not <key>=<value>: " + line);
            }
            words.put(line.substring(0, split), line.substring(split + 1));
        }
        return Map.copyOf(words);
    }
}
