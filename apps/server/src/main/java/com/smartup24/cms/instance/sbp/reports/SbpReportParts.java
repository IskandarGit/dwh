package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.reports.SbpDimParts.Path;
import com.smartup24.cms.instance.sbp.reports.SbpLenta.Period;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.FileRow;
import com.smartup24.cms.instance.sbp.reports.SbpLentaParts.Info;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** What a counted report is made of: a cell being counted, a part of a key, a line, a column, how a load is used, the result and what a cell is explained with. */
final class SbpReportParts {

    private SbpReportParts() {}

    /** What a value of a cell is counted from. */
    static final class Acc {
        double sum;
        int cnt;
        double min = Double.NaN;
        double max = Double.NaN;

        @Nullable
        Set<String> set;

        /** A count of rows: the row of a file counted last. */
        @Nullable
        FileRow row;

        int[] ids = new int[4];
        int kept;
        int n;

        void keep(int index) {
            if (kept >= SbpReportBuilder.MAX_IDS) {
                return;
            }
            if (kept == ids.length) {
                ids = Arrays.copyOf(ids, Math.min(SbpReportBuilder.MAX_IDS, ids.length * 2));
            }
            ids[kept++] = index;
        }

        Set<String> set() {
            Set<String> known = set;
            if (known == null) {
                known = new HashSet<>();
                set = known;
            }
            return known;
        }
    }

    /** A cut of a row or of a column of the table: how it is told apart, signed and ordered. */
    record Part(String key, String label, String sort, boolean miss) {}

    /**
     * A row of the table.
     *
     * @param kind "total" — the grand total, "row", "sub" — the subtotal of the first cut
     * @param miss a row of what is not set, empty, not in the book or has no period
     * @param cells by the columns of the table, by the values of the report; null — nothing to show
     */
    record Line(String key, String kind, List<String> labels, boolean miss, List<List<@Nullable Double>> cells) {}

    /**
     * A column of the table.
     *
     * @param label the labels of its cuts, through a dot
     * @param labels the labels of its cuts, one for a cut: the total of the first cut has the label of that cut alone,
     *     the total of the columns has none
     * @param sub the total of the first cut of the columns
     */
    record Col(String key, String label, List<String> labels, boolean sub) {}

    /** How a load took part in the report. */
    static final class Use {
        final Source source;
        final Info info;
        final Map<String, Path> paths = new HashMap<>();
        final List<String> reasons = new ArrayList<>();
        final Set<Integer> usedRows = new HashSet<>();
        final Set<Integer> unsetRows = new HashSet<>();
        final Set<Integer> lostRows = new HashSet<>();
        List<String> noPathDims = List.of();
        List<String> noPathFilters = List.of();
        boolean grey;
        int used;
        int skipped;

        Use(Source source, Info info) {
            this.source = source;
            this.info = info;
        }
    }

    /**
     * A counted report.
     *
     * @param error why there is no table: one of the {@code ERROR_*}; null — there is one
     * @param values the names of the values, in full
     * @param shortValues the names of the values as the head of the table shows them
     * @param kinds the kind of every value: one of the {@code KIND_*}
     * @param rowHeads the names of the fields of the rows, one for a field
     * @param firstPeriod the earliest period of the counted entries: "2026-01", else "2026-Q1", else "2026" — by the
     *     finest step the entries have; null — no entry has a period
     * @param lastPeriod the latest one, written the same way
     * @param periodLine the two in words, and that the report is a running total; empty — nothing to say
     * @param pathLines always empty: a row takes the first way that gives anything, and the ways of every file are
     *     told under the table, by the file
     * @param cells what every cell is counted from: by the key of the row, by the key of the column
     */
    record Result(
            @Nullable String error,
            List<Use> sources,
            List<Line> lines,
            List<Col> cols,
            List<String> values,
            List<String> shortValues,
            List<String> kinds,
            List<String> rowHeads,
            @Nullable String firstPeriod,
            @Nullable String lastPeriod,
            String periodLine,
            List<String> pathLines,
            Map<String, Map<String, Acc[]>> cells,
            int lentaRows,
            int used,
            int usedFileRows,
            int loadedFileRows,
            List<String> warnings) {

        boolean ok() {
            return error == null;
        }

        static Result failed(String error) {
            List<String> none = List.of();
            return new Result(
                    error, List.of(), List.of(), List.of(), none, none, none, none, null, null, "", none, Map.of(), 0,
                    0, 0, 0, none);
        }
    }

    /** An entry of the ribbon a value of a cell is counted from. */
    record ExplainRow(
            String file,
            String sheet,
            int rowNo,
            String col,
            @Nullable Double value,
            @Nullable String text) {}

    /** What a value of a cell is made of: {@code n} entries, the first of them listed. */
    record ExplainPart(String name, int n, List<ExplainRow> rows) {}

    /**
     * The periods of the counted entries, from the earliest to the latest, by the finest step they have: months when
     * any entry names a month (an entry of a whole quarter or year neither narrows nor widens them), else quarters,
     * else years.
     */
    static final class Span {
        private static final int GRAINS = 3;
        private final @Nullable String[] first = new String[GRAINS];
        private final @Nullable String[] last = new String[GRAINS];

        void take(@Nullable Period period) {
            if (period == null) {
                return;
            }
            int grain = period.m() > 0 ? 0 : period.q() > 0 ? 1 : 2;
            String key = period.key();
            String low = first[grain];
            String high = last[grain];
            if (low == null || key.compareTo(low) < 0) {
                first[grain] = key;
            }
            if (high == null || key.compareTo(high) > 0) {
                last[grain] = key;
            }
        }

        @Nullable
        String first() {
            return finest(first);
        }

        @Nullable
        String last() {
            return finest(last);
        }

        private static @Nullable String finest(@Nullable String[] keys) {
            for (String key : keys) {
                if (key != null) {
                    return key;
                }
            }
            return null;
        }
    }

    /** A row or a column of the table while the entries go by. */
    record RowKey(String key, List<Part> parts) {

        boolean miss() {
            for (Part part : parts) {
                if (part.miss()) {
                    return true;
                }
            }
            return false;
        }
    }

    record LineHead(String key, String kind, List<String> labels, boolean miss) {}
}
