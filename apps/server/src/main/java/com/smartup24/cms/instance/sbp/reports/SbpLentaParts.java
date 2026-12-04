package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpCheck;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** What the tape of values is made of: the key of an entry, the row of a file it came from, the entry and what is known of its load. */
final class SbpLentaParts {

    private SbpLentaParts() {}

    /** What a link column of a row points at: nothing (an empty cell), a row of the book, or a value not in it. */
    static final class Key {
        final @Nullable Long refId;
        final String dk;
        final boolean empty;
        final boolean found;
        final @Nullable String code;

        Key(@Nullable Long refId, String dk, boolean empty, boolean found, @Nullable String code) {
            this.refId = refId;
            this.dk = dk;
            this.empty = empty;
            this.found = found;
            this.code = code;
        }
    }

    /** What the entries of one row of a file share. */
    static final class FileRow {
        final int n;
        final Key[] keys;
        final @Nullable Period[] dates;
        final @Nullable String[] raw;

        FileRow(int n, Key[] keys, @Nullable Period[] dates, @Nullable String[] raw) {
            this.n = n;
            this.keys = keys;
            this.dates = dates;
            this.raw = raw;
        }
    }

    /** One number of the ribbon. */
    static final class Entry {
        final Info info;
        final FileRow k;
        final @Nullable Period period;
        final String name;
        final String letter;
        final double value;
        final @Nullable String idv;
        boolean shadow;

        Entry(
                Info info,
                FileRow k,
                @Nullable Period period,
                String name,
                String letter,
                double value,
                @Nullable String idv) {
            this.info = info;
            this.k = k;
            this.period = period;
            this.name = name;
            this.letter = letter;
            this.value = value;
            this.idv = idv;
        }
    }

    /** A date column of a load. */
    record DateCol(String letter, String name) {}

    /** What the ribbon knows of one load. */
    static final class Info {
        final Source load;
        final int year;
        final List<Column> columns;
        final Map<String, Integer> columnAt = new HashMap<>();
        final Map<String, Integer> keyAt = new HashMap<>();
        final Map<String, Integer> dateAt = new HashMap<>();
        final List<DateCol> dateCols = new ArrayList<>();
        final Map<String, Integer> measures = new LinkedHashMap<>();
        final Map<String, List<String>> measureCols = new LinkedHashMap<>();
        final Set<String> idNames = new HashSet<>();
        final Map<String, String> fallbacks = new HashMap<>();
        final List<Entry> entries = new ArrayList<>();
        boolean hasHeaderPeriod;
        int rows;
        int rowCount;
        Map<String, @Nullable Period> periods = new LinkedHashMap<>();
        int shadowed;
        int rejected;
        boolean hasTotal;
        int totalCols;
        int totalBad;
        final Set<String> shadowedKeys = new LinkedHashSet<>();
        final Set<Long> shadowedBy = new LinkedHashSet<>();
        boolean snapshot;

        Info(Source load, int year, List<Column> columns) {
            this.load = load;
            this.year = year;
            this.columns = columns;
        }

        /** Where the period of the rows comes from: as the load keeps it, else as the program chooses. */
        String periodSource() {
            String kept = load.load().periodSource();
            if (kept != null) {
                return kept;
            }
            if (hasHeaderPeriod) {
                return SbpCheck.PERIOD_HEADER;
            }
            return dateCols.isEmpty()
                    ? SbpCheck.PERIOD_LOAD
                    : dateCols.getFirst().letter();
        }

        /** The entries of the load that are in the reports: not shadowed by a newer file. */
        List<Entry> live() {
            return shadowed == 0
                    ? entries
                    : entries.stream().filter(entry -> !entry.shadow).toList();
        }
    }
}
