package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.sbp.loads.SbpColumnShapes.Col;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Cut;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import java.util.ArrayList;
import java.util.List;

/** The cuts of a sheet: blocks of rows that tell the same totals in another breakdown. */
public final class SbpTotalCuts {

    private SbpTotalCuts() {}

    /** The cuts as ranges of rows; empty — the sheet is one piece. */
    static List<int[]> cuts(List<Row> data) {
        List<int[]> cuts = new ArrayList<>();
        int start = 0;
        for (int k = 0; k < data.size(); k++) {
            Row row = data.get(k);
            if (!row.total || row.blockFrom < 0 || !row.blockAbove) {
                continue;
            }
            int first = start;
            while (first < k && data.get(first).total) {
                first++;
            }
            if (first >= k || row.blockFrom != first) {
                continue;
            }
            boolean rowsBelow = false;
            for (int below = k + 1; below < data.size(); below++) {
                rowsBelow |= !data.get(below).total;
            }
            if (!rowsBelow) {
                continue;
            }
            cuts.add(new int[] {start, k - 1});
            start = k;
        }
        cuts.add(new int[] {start, data.size() - 1});
        return cuts.size() > 1 ? cuts : List.of();
    }

    static Cut cut(List<Col> loaded, List<Row> data, int from, int to) {
        List<Row> rows = new ArrayList<>();
        for (int at = from; at <= to; at++) {
            if (!data.get(at).total) {
                rows.add(data.get(at));
            }
        }
        if (rows.isEmpty()) {
            return new Cut(0, 0, List.of());
        }
        int key = -1;
        for (int at = 0; at < loaded.size() && key < 0; at++) {
            if (loaded.get(at).link()) {
                key = at;
            }
        }
        for (int at = 0; at < loaded.size() && key < 0; at++) {
            if (loaded.get(at).role.equals(SbpColumns.ROLE_TEXT) && holdsWord(rows, at)) {
                key = at;
            }
        }
        List<String> title = new ArrayList<>();
        if (key >= 0) {
            for (Row row : rows) {
                Cell cell = row.cells[key];
                if (cell != null && title.size() < SbpTotals.TITLE_VALUES) {
                    title.add(cell.text());
                }
            }
        }
        return new Cut(rows.getFirst().rowNo, rows.getLast().rowNo, title);
    }

    static boolean holdsWord(List<Row> rows, int column) {
        for (Row row : rows) {
            Cell cell = row.cells[column];
            if (cell != null && cell.word()) {
                return true;
            }
        }
        return false;
    }
}
